package com.aftersales.care.api.equipment;

import com.aftersales.care.application.equipment.EquipmentService;
import com.aftersales.care.domain.equipment.Equipment;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 只提供设备与订单查询。客户一时找不到设备时也可以先提交售后问题。 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class EquipmentController {
    private final EquipmentService equipment;

    /** 列出当前用户可以选择的设备和关联订单，供提单或补充资料时使用。 */
    @GetMapping("/devices")
    public List<Equipment> devices(@SessionAttribute Actor actor) {
        return equipment.devices(actor);
    }
}
