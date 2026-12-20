package com.aftersales.care.application.catalog;

import java.util.*;

/** 保存每次发布审核所依据的评测和技术岗的决定，避免同一版本被重复审批。 */
public interface ReleaseReviews {
    /** 只有提交人单独调试成功、同一版本最近一次评测也通过，才接受审核申请。 */
    boolean submit(String id, String applicant);

    /** 列出待审版本和相关的评测结果，隐藏测试时使用的密钥。 */
    List<Map<String, Object>> queue();

    /** 保存审批人对送审版本的决定。版本已经处理过或申请人自己审批时返回失败。 */
    boolean decide(String id, String reviewer, boolean approved, String opinion);
}
