package life.majiang.community.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 点赞接口的返回体。
 *
 * <p>用类而不是 Map 的原因：字段名由编译器检查，拼错直接编译失败；
 * Map 的 key 是字符串，写错要等前端说「拿不到值」才发现。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LikeStateDTO {

    /** 当前用户是否已点赞 */
    private boolean liked;

    /** 当前帖子的点赞总数 */
    private long count;
}
