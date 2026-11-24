package life.majiang.community.mapper;

import life.majiang.community.dto.QuestionQueryDTO;
import life.majiang.community.model.Question;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface QuestionExtMapper {
    int incView(Question record);

    int incCommentCount(Question record);

    int incLikeCount(Question record);

    /**
     * 直接把 like_count 覆盖成指定值。
     * 定时落库用这个而不是 incLikeCount —— Redis 里的值才是准的，直接覆盖比算差值简单。
     */
    int updateLikeCountById(@Param("id") Long id, @Param("likeCount") Integer likeCount);

    List<Question> selectRelated(Question question);

    Integer countBySearch(QuestionQueryDTO questionQueryDTO);

    List<Question> selectBySearch(QuestionQueryDTO questionQueryDTO);

    List<Question> selectSticky();
    /**
     * 游标分页：按主键顺序，每批取 size 条。
     * 相比 RowBounds 的「全表查回内存再裁剪」，这里由数据库负责 limit，只返回需要的行。
     */
    List<Question> selectByCursor(@Param("lastId") Long lastId, @Param("size") int size);

}