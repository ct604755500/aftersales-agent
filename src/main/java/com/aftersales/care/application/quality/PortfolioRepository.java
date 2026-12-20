package com.aftersales.care.application.quality;

import com.aftersales.care.domain.quality.PortfolioCount;
import java.util.List;

/** 提供运营助手需要的申请数量统计，不读取客户问题正文。 */
public interface PortfolioRepository {
    /** 按类型和状态统计申请数量。一张单同时申请维修和退款时分别计数。 */
    List<PortfolioCount> totals();
}
