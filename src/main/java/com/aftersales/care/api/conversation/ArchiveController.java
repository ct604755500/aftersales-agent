package com.aftersales.care.api.conversation;

import com.aftersales.care.application.quality.KnowledgeReviewService;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.memory.extraction.MemoryArchiver;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 供内部人员查看结案审核列表，并由主管选择可以写入长期记忆的案例。 */
@RestController
@RequestMapping("/api/context")
@RequiredArgsConstructor
public class ArchiveController {
    private final KnowledgeReviewService reviews;

    /** 供内部人员查看哪些已结案的申请还在等待归档审核。 */
    @GetMapping("/reviews")
    public List<Map<String, Object>> list(@SessionAttribute Actor actor) {
        return reviews.list(actor);
    }

    private final MemoryArchiver archiver;

    /** 主管确认后，将去除敏感信息的处理记录写入长期记忆。未核实设备的申请不能归档。 */
    @PostMapping("/{claim}/archive")
    public void archive(@SessionAttribute Actor actor, @PathVariable String claim) {
        archiver.archive(actor, claim);
    }
}
