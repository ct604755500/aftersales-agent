package com.aftersales.care.domain.quality;

/** 按申请类型和办理状态汇总的数量，例如有多少项维修申请正在处理中。 */
public record PortfolioCount(String kind, String state, long total) {
    /** 把一组统计结果写成运营助手可读的文字，例如某类申请有多少项正在处理。 */
    public String display() {
        return kind + " · " + state + "   " + total + " 项";
    }
}
