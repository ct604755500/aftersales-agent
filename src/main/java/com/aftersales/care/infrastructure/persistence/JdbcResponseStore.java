package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.application.aftersales.ResponseStore;
import com.aftersales.care.domain.aftersales.ResponsePolicy;
import java.util.*;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;

/** 保存当前时限规则和每张申请的计时进度，支持暂停后从剩余时间继续计算。 */
@Repository
@RequiredArgsConstructor
public class JdbcResponseStore implements ResponseStore {
    private final JdbcTemplate db;

    /** 读取当前生效的时限设置。主管尚未保存过设置时，由服务层提供默认值。 */
    public Optional<ResponsePolicy> current() {
        return db
                .query(
                        "select * from response_policy where id=1",
                        DataClassRowMapper.newInstance(ResponsePolicy.class))
                .stream()
                .findFirst();
    }

    /** 第一次保存时只允许创建一条配置。以后修改时核对版本号，拒绝覆盖其他人刚保存的设置。 */
    public boolean save(ResponsePolicy p, String editor) {
        long now = System.currentTimeMillis();
        if (p.revision() == 0) {
            try {
                return db.update(
                                "insert into response_policy values(1,1,?,?,?,?,?,?,?,?)",
                                p.acceptHours(),
                                p.contactHours(),
                                p.defaultHours(),
                                p.visitHours(),
                                p.workingDays(),
                                p.holidays(),
                                editor,
                                now)
                        == 1;
            } catch (org.springframework.dao.DuplicateKeyException conflict) {
                return false;
            }
        }
        return db.update(
                        "update response_policy set revision=revision+1,accept_hours=?,contact_hours=?,default_hours=?,visit_hours=?,working_days=?,holidays=?,updated_by=?,updated=? where id=1 and revision=?",
                        p.acceptHours(),
                        p.contactHours(),
                        p.defaultHours(),
                        p.visitHours(),
                        p.workingDays(),
                        p.holidays(),
                        editor,
                        now,
                        p.revision())
                == 1;
    }

    /** 申请重新打开时重新计算接单和联系时间，清除上一轮的暂停标记，保留以前发过的通知。 */
    public void start(String id, long accept, long contact) {
        if (db.update(
                        "update response_clock set accept_by=?,contact_by=?,accepted=false,contacted=false,pause_at=null,resume_due=null where claim_id=?",
                        accept,
                        contact,
                        id)
                == 0)
            db.update(
                    "insert into response_clock values(?,?,?,null,null,false,false)",
                    id,
                    accept,
                    contact);
    }

    /** 暂停期间保留剩余时长。此时只能补充、撤回、催办或恢复计时，不能派工或送审。 */
    public Long track(String id, String action, long now, Long due, ResponsePolicy rule) {
        List<Map<String, Object>> rows =
                db.queryForList("select * from response_clock where claim_id=?", id);
        if (rows.isEmpty()) {
            check(!Set.of("暂停计时", "恢复计时").contains(action), "没有有效计时器");
            return due;
        }
        Map<String, Object> c = rows.getFirst();
        Long paused = (Long) c.get("pause_at");
        if (action.equals("恢复计时")) {
            check(paused != null, "尚未暂停");
            db.update(
                    "update response_clock set pause_at=null,resume_due=null,accept_by=?,contact_by=? where claim_id=?",
                    resume(c.get("accept_by"), paused, now, rule),
                    resume(c.get("contact_by"), paused, now, rule),
                    id);
            long resumed = resume(c.get("resume_due"), paused, now, rule);
            db.update("update complaint_detail set promise_at=? where claim_id=?", resumed, id);
            return resumed;
        }
        check(paused == null || Set.of("补充", "撤回", "催办").contains(action), "请先恢复计时");
        if (action.equals("暂停计时")) {
            check(due != null && due > now, "已超时或无有效期限");
            db.update(
                    "update response_clock set pause_at=?,resume_due=? where claim_id=?",
                    now,
                    due,
                    id);
            return null;
        }
        if (action.equals("受理"))
            db.update("update response_clock set accepted=true where claim_id=?", id);
        if (action.equals("联系客户"))
            db.update("update response_clock set contacted=true where claim_id=?", id);
        return due;
    }

    /** 已经到期的提醒保留原时间。尚未到期的提醒从恢复办理时起继续计算剩余时长。 */
    private long resume(Object at, long paused, long now, ResponsePolicy rule) {
        if (at == null) return now;
        long before = ((Number) at).longValue();
        return before <= paused ? before : rule.advance(now, rule.remaining(paused, before));
    }
}
