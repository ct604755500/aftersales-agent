package com.aftersales.care.application.quality;

import com.aftersales.care.application.aftersales.ServiceEvidenceRepository;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 内部人员可以查看结案归档队列，实际归档由主管另行确认。 */
@Service
@RequiredArgsConstructor
public class KnowledgeReviewService {
    private final ServiceEvidenceRepository repository;

    /** 检查内部人员身份后，列出已结案申请的归档审核状态。 */
    public List<Map<String, Object>> list(Actor actor) {
        actor.requireStaff();
        return repository.reviews();
    }
}
