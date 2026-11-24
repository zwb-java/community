package life.majiang.community.controller;

import life.majiang.community.dto.LikeStateDTO;
import life.majiang.community.dto.ResultDTO;
import life.majiang.community.exception.CustomizeErrorCode;
import life.majiang.community.mapper.QuestionMapper;
import life.majiang.community.model.User;
import life.majiang.community.service.LikeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;

import javax.servlet.http.HttpServletRequest;

/**
 * 帖子点赞接口。
 *
 * <pre>
 *   POST   /like/{questionId}   点赞
 *   DELETE /like/{questionId}   取消点赞
 *   GET    /like/{questionId}   查询当前用户的点赞状态与总数
 * </pre>
 *
 * 三个接口都返回 {liked: 是否已赞, count: 当前总数}，前端拿到后直接改按钮状态和数字。
 */
@Controller
public class LikeController {

    @Autowired
    private LikeService likeService;

    @Autowired
    private QuestionMapper questionMapper;

    @ResponseBody
    @RequestMapping(value = "/like/{questionId}", method = RequestMethod.POST)
    public Object like(@PathVariable("questionId") Long questionId,
                       HttpServletRequest request) {
        User user = currentUser(request);
        if (user == null) {
            return ResultDTO.errorOf(CustomizeErrorCode.NO_LOGIN);
        }
        if (user.getDisable() != null && user.getDisable() == 1) {
            return ResultDTO.errorOf(CustomizeErrorCode.USER_DISABLE);
        }
        // 帖子不存在就别往 Redis 里写脏数据
        if (questionMapper.selectByPrimaryKey(questionId) == null) {
            return ResultDTO.errorOf(CustomizeErrorCode.QUESTION_NOT_FOUND);
        }
        long count = likeService.like(questionId, user.getId());
        return ResultDTO.okOf(new LikeStateDTO(true, count));
    }

    @ResponseBody
    @RequestMapping(value = "/like/{questionId}", method = RequestMethod.DELETE)
    public Object unlike(@PathVariable("questionId") Long questionId,
                         HttpServletRequest request) {
        User user = currentUser(request);
        if (user == null) {
            return ResultDTO.errorOf(CustomizeErrorCode.NO_LOGIN);
        }
        long count = likeService.unlike(questionId, user.getId());
        return ResultDTO.okOf(new LikeStateDTO(false, count));
    }

    @ResponseBody
    @RequestMapping(value = "/like/{questionId}", method = RequestMethod.GET)
    public ResultDTO<LikeStateDTO> state(@PathVariable("questionId") Long questionId,
                                         HttpServletRequest request) {
        User user = currentUser(request);
        long count = likeService.count(questionId);
        boolean liked = user != null && likeService.hasLiked(questionId, user.getId());
        return ResultDTO.okOf(new LikeStateDTO(liked, count));
    }

    private User currentUser(HttpServletRequest request) {
        return (User) request.getSession().getAttribute("user");
    }
}
