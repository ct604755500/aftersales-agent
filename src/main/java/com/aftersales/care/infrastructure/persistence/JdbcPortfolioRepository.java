package com.aftersales.care.infrastructure.persistence;

import com.aftersales.care.application.quality.PortfolioRepository;
import com.aftersales.care.domain.quality.PortfolioCount;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 为运营分析按业务类型和办理进度统计申请数，避免返回单个客户的资料。 */
@Repository
@RequiredArgsConstructor
public class JdbcPortfolioRepository implements PortfolioRepository {
    private final JdbcTemplate db;

    /** 按类型和当前状态统计各有多少项申请，不返回客户描述或订单明细。 */
    @Override
    public List<PortfolioCount> totals() {
        return db.query(
                "select kind,state,count(*) as total from claim group by kind,state order by kind,state",
                (r, i) -> new PortfolioCount(r.getString(1), r.getString(2), r.getLong(3)));
    }
}
