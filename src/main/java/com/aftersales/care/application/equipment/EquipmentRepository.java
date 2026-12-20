package com.aftersales.care.application.equipment;

import com.aftersales.care.domain.equipment.Equipment;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Optional;

/** 只读查询客户购买的设备。提单前可以锁定设备记录，防止重复申请。 */
public interface EquipmentRepository {
    /** 列出当前账号能查询的设备及销售单号，供客户选定具体设备。 */
    List<Equipment> visible(Actor actor);

    /** 检查设备是否可见，并锁定这条设备记录，防止两人同时为它重复提单。 */
    Optional<String> lockCompany(Actor actor, String device);
}
