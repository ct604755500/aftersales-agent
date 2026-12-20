package com.aftersales.care.domain.equipment;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDate;

/**
 * 从订单和设备档案中读取的设备信息，用来核对客户说的是哪台机器。
 *
 * @param id 设备编号
 * @param company 购买设备的企业
 * @param label 设备名称
 * @param saleNo 关联的销售订单号
 * @param site 设备所在地点，例如一号车间
 * @param warrantyUntil 档案记录的保修截止日
 * @param purchased 购买日期，用于匹配“去年买的”等线索
 * @param model 设备型号
 */
public record Equipment(
        String id,
        String company,
        String label,
        @JsonProperty("sale_no") String saleNo,
        String site,
        @JsonProperty("warranty_until") LocalDate warrantyUntil,
        LocalDate purchased,
        String model) {}
