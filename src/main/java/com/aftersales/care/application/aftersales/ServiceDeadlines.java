package com.aftersales.care.application.aftersales;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.domain.aftersales.ResponsePolicy;
import com.aftersales.care.domain.identity.Actor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 根据合同时限、服务规则和假期设置计算每项申请的提醒、超时和回访时间。 */
@Service
public class ServiceDeadlines {
    private final ResponseStore store;
    private final ResponsePolicy defaults;

    /** 从应用配置中读取初始时限。主管在页面保存规则后，优先使用数据库中的设置。 */
    public ServiceDeadlines(
            ResponseStore store,
            @Value("${care.sla-hours}") int hours,
            @Value("${care.followup-hours}") int after) {
        this.store = store;
        defaults = new ResponsePolicy(0, 2, 8, hours, after, false, "");
    }

    /** 供主管查看当前生效的响应时限、回访间隔和假期设置。 */
    public ResponsePolicy read(Actor actor) {
        actor.requireAdmin();
        return current();
    }

    /** 保存新规则，只影响后续排期。已经承诺的处理时间保持不变。 */
    public void save(Actor actor, ResponsePolicy rule) {
        actor.requireAdmin();
        check(store.save(rule, actor.name()), "策略已更新，请刷新");
    }

    /** 读取当前有效的规则，方便一次办理中的各项计算使用相同设置。 */
    public ResponsePolicy current() {
        return store.current().orElse(defaults);
    }

    /** 为新申请或重新打开的申请算出最晚接单时间和最晚联系时间。 */
    public void start(String claim, long now, ResponsePolicy p) {
        store.start(claim, p.deadline(now, p.acceptHours()), p.deadline(now, p.contactHours()));
    }

    /** 在更新申请的同时处理计时。重新打开申请时重新计时，恢复办理时补回暂停期间的时间。 */
    public Long track(String claim, String action, long now, Long due, ResponsePolicy p) {
        if (action.equals("重开")) {
            start(claim, now, p);
            return due;
        }
        return store.track(claim, action, now, due, p);
    }

    /** 没有可用的合同时，按默认时限计算最晚处理时间。 */
    public long due(long now) {
        ResponsePolicy p = current();
        return p.deadline(now, p.defaultHours());
    }

    /** 从客户确认完成时算起，满指定小时数后安排回访。周末和节假日也计入这段时间。 */
    public long followUp(long now) {
        return now + java.time.Duration.ofHours(current().visitHours()).toMillis();
    }
}
