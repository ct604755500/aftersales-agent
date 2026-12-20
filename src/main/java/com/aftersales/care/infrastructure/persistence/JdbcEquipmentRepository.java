package com.aftersales.care.infrastructure.persistence;

import com.aftersales.care.application.equipment.EquipmentRepository;
import com.aftersales.care.domain.equipment.Equipment;
import com.aftersales.care.domain.identity.Actor;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 关联设备和销售明细查询购买信息。没有同步销售明细时仍保留设备线索。 */
@Repository
@RequiredArgsConstructor
public class JdbcEquipmentRepository implements EquipmentRepository {
    private final JdbcTemplate db;

    /** 客户只能查本企业设备，内部人员可以跨企业查询。结果按设备编号排列。 */
    @Override
    public List<Equipment> visible(Actor actor) {
        return db.query(
                "select e.*,s.purchased,i.model from equipment e left join sales_item i on i.device=e.id and i.sale_no=e.sale_no left join sales_order s on s.sale_no=i.sale_no and s.account_id=(select id from customer_account where company=e.company) where e.company=? or ? order by e.id",
                (r, i) ->
                        new Equipment(
                                r.getString("id"),
                                r.getString("company"),
                                r.getString("label"),
                                r.getString("sale_no"),
                                r.getString("site"),
                                r.getObject("warranty_until", LocalDate.class),
                                r.getObject("purchased", LocalDate.class),
                                r.getString("model")),
                actor.company(),
                actor.staff());
    }

    /** 确认用户能查看这台设备后锁定记录。新建申请和补录订单都要先取得这把锁，避免同时受理重复申请。 */
    @Override
    public Optional<String> lockCompany(Actor actor, String device) {
        return db
                .queryForList(
                        "select company from equipment where id=? and (company=? or ?) for update",
                        String.class,
                        device,
                        actor.company(),
                        actor.staff())
                .stream()
                .findFirst();
    }
}
