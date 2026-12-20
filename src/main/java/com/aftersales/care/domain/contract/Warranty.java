package com.aftersales.care.domain.contract;

import java.time.LocalDate;

/** 订单上记载的保修期限。是否免费还要看合同约定和具体服务内容。 */
public record Warranty(String saleNumber, LocalDate endDate) {
    /** 告诉客户对应的销售单号和保修截止日，提醒客户另行核实费用。 */
    public String description() {
        return "销售单 " + saleNumber + "，档案保修截止 " + endDate + "，具体费用需核对服务条款。";
    }
}
