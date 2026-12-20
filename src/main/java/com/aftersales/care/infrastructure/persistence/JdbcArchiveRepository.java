package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.memory.extraction.ArchiveRepository;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 从已经结案的申请中提取允许归档的操作记录，不复制客户输入的自由文本。 */
@Repository
@RequiredArgsConstructor
public class JdbcArchiveRepository implements ArchiveRepository {
    private final JdbcTemplate db;

    /** 只为已经完成且仍在等待审核的申请准备归档资料，按待审版本确定文件名。 */
    @Override
    public Map<String, Object> completed(String claim) {
        List<Map<String, Object>> rows =
                db.queryForList(
                        "select c.kind,s.device,k.revision from claim c join service_case s on s.id=c.case_id join knowledge_review k on k.claim_id=c.id where c.id=? and state='已完成' and k.status='PENDING'",
                        claim);
        check(!rows.isEmpty(), "只能归档已完成申请");
        return rows.getFirst();
    }

    /** 按发生顺序只提取操作和时间，不带客户原话、办理人姓名或附件内容。 */
    @Override
    public List<Map<String, Object>> timeline(String claim) {
        return db.queryForList(
                "select action,happened from case_event where claim_id=? order by seq", claim);
    }
}
