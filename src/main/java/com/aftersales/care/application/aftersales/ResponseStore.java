package com.aftersales.care.application.aftersales;

import com.aftersales.care.domain.aftersales.ResponsePolicy;
import java.util.Optional;

/** 保存响应时限规则，记录每项申请的接单、联系和暂停时间。 */
public interface ResponseStore {
    /** 读取主管保存的时限规则。如果还没配置，由调用方使用默认值。 */
    Optional<ResponsePolicy> current();

    /** 保存前检查版本号，避免用旧页面上的设置覆盖别人刚做的修改。 */
    boolean save(ResponsePolicy rule, String editor);

    /** 申请第一次受理或重新打开时，分别设置接单和首次联系客户的提醒时间。 */
    void start(String id, long accept, long contact);

    /** 记录接单、联系或暂停等操作，返回调整后的截止时间。暂停期间没有截止时间。 */
    Long track(String id, String action, long now, Long due, ResponsePolicy rule);
}
