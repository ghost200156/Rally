package cn.rally.controller;

import cn.rally.dto.PostRequest;
import cn.rally.service.CommunityService;
import cn.rally.vo.FeedView;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class CommunityController {
    private final CommunityService community;

    public CommunityController(CommunityService community) {
        this.community=community;
    }

    @PostMapping("/{kind:follow|like|punch}/{id}")
    void mark(@ModelAttribute("uid") long user,@PathVariable String kind,@PathVariable long id,
              @RequestParam(defaultValue="true") boolean on) {
        community.mark(user,kind,id,on);
    }

    @PostMapping("/notes")
    void publish(@ModelAttribute("uid") long user,@RequestBody PostRequest draft) {
        community.publish(user,draft.body(),draft.photo());
    }

    @GetMapping("/notes")
    List<FeedView> feed(@ModelAttribute("uid") long user,@RequestParam(defaultValue="9223372036854775807") long before,
                @RequestParam(defaultValue="false") boolean only) {
        return community.feed(user,before,only);
    }
}
