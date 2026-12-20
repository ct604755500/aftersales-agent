package com.aftersales.care.api.complaint;

/** 客户提交成功后拿到的服务单号。它指向整张服务单，各项维修、退款申请另有编号。 */
public record CaseReceipt(String id) {}
