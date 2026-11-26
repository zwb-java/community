package life.majiang.community.service;
import life.majiang.community.mapper.QuestionExtMapper;
import life.majiang.community.mapper.QuestionMapper;
import life.majiang.community.model.Question;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
@Service
@Slf4j
public class LikeService {
    private static  final String SET_KEY_PATTERN ="like:q:%d";
    private static  final String CNT_KEY_PATTERN ="like:cnt:%d";

    @Autowired
    private QuestionMapper questionMapper;
    @Autowired
    private QuestionExtMapper questionExtMapper;
    @Autowired
    private StringRedisTemplate redisTemplate;


    private String setKey(Long questionid ){
        return String.format(SET_KEY_PATTERN,questionid);
    }
    private String cntKey(Long questionid){
        return String.format(CNT_KEY_PATTERN,questionid);
    }

    private void  ensureCountInitialized(Long questionId,String cntKey){
        Boolean exists =redisTemplate.hasKey(cntKey);
        if(Boolean.TRUE.equals(exists)){
            return;
        }
        redisTemplate.opsForValue().setIfAbsent(cntKey,String.valueOf(countInDb(questionId)));
    }

    private long countInDb(Long questionId){
        Question question = questionMapper.selectByPrimaryKey(questionId);
        if(question == null || question.getLikeCount()==null){
            return 0L;
        }
        return question.getLikeCount();

    }

    private  long readCount(String cntKey){
        String cached =redisTemplate.opsForValue().get(cntKey);
        if(cached==null){
            return 0L;
        }
         try {
             return Long.parseLong(cached);
         }catch (NumberFormatException e){
             log.warn("REdis 计数不是数字 按0处理，key={}, value={}",cntKey,cached);
             return  0L;
         }
    }

    private long incrInDb(Long questionId,int delta){
        Question update =new Question();
        update.setId(questionId);
        update.setLikeCount(delta);
        questionExtMapper.incLikeCount(update);
        long now =countInDb(questionId);
        return  Math.max(now,0L);
    }

    public long like(Long questionId,Long userId){
        String setKey =setKey(questionId);
        String cntKey =cntKey(questionId);
        try{
        Long added =redisTemplate.opsForSet().add(setKey,String.valueOf(userId));

        if(added !=null &&added ==1L){
            ensureCountInitialized(questionId,cntKey);
            redisTemplate.opsForValue().increment(cntKey);
        }
        return readCount(cntKey);
    }catch (Exception e){
        log.error("like redis failed, fallback to db. qid={}, uid={}", questionId, userId, e);
        return incrInDb(questionId,1);}
    }

    public  long unlike(Long questionId,Long userId){
        String setKey =setKey(questionId);
        String cntKey =cntKey(questionId);
        try{
            Long removed=redisTemplate.opsForSet().remove(setKey,String.valueOf(userId));
            if(removed !=null &&removed ==1L){
                Long value =redisTemplate.opsForValue().decrement(cntKey);
                if(value !=null && value<0){
                    redisTemplate.opsForValue().set(cntKey,"0");
                    return 0L;
                }
                return value ==null ? 0L:value;
            }
            return readCount(cntKey);

        }catch (Exception e){
            log.error("unlike redis failed, fallback to db. qid={}, uid={}", questionId, userId, e);
            return  incrInDb(questionId,-1);
        }
    }
    public boolean hasLiked(Long questionId,Long userId){
        if (userId == null){
            return false;
        }
        try{ //是否点赞过
            Boolean member = redisTemplate.opsForSet().isMember(setKey(questionId),String.valueOf(userId));
            return Boolean.TRUE.equals(member);

        }catch (Exception e){
            log.error("hasLiked redis failed. qid={}, uid={}", questionId, userId, e);
            return false;
        }
    }
    public long count(Long questionId){
        String cntKey=cntKey(questionId);
        try{
            String cached = redisTemplate.opsForValue().get(cntKey);
            if(cached !=null){
                return  Long.parseLong(cached);
            }
            long dbCount=countInDb(questionId);
            ensureCountInitialized(questionId,cntKey);
            return dbCount;
        }catch (Exception e){
            log.error("count redis failed, fallback to db. qid={}", questionId, e);
            return  countInDb(questionId);
        }
    }


}
