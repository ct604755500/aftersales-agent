package com.aftersales.care.domain.contract;

import java.util.ArrayList;
import java.util.List;

/** 根据申请类型列出要核对的资料。材料齐全后仍需人工检查真实性。 */
public final class DocumentPolicy {
    /** 材料清单由固定规则生成，无需创建实例。 */
    private DocumentPolicy() {}

    /** 比对订单关联情况和已上传的材料类型，列出仍需补齐的项目。 */
    public static List<String> missing(String kind, boolean linked, List<String> present) {
        List<String> required = new ArrayList<>();
        if (!linked) required.add("销售订单");
        if (kind.equals("退款")) required.addAll(List.of("申请函", "验收记录", "异常证据"));
        if (kind.equals("费用复核")) required.addAll(List.of("报价单", "收费凭证"));
        required.removeAll(present);
        return required;
    }
}
