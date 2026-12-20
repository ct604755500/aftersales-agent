package com.aftersales.care.application.equipment;

import com.aftersales.care.domain.equipment.Equipment;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 为当前用户提供可以选择的设备和销售订单。 */
@Service
@RequiredArgsConstructor
public class EquipmentService {
    private final EquipmentRepository repository;

    /** 按登录身份查询可选设备。售后服务只读取设备信息，不提供设备增删改。 */
    public List<Equipment> devices(Actor actor) {
        return repository.visible(actor);
    }
}
