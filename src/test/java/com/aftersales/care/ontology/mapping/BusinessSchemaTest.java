package com.aftersales.care.ontology.mapping;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import org.apache.jena.rdf.model.*;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** 在内存中改坏一份本体副本，确认系统能在处理客户请求前发现错误。 */
class BusinessSchemaTest {
    private static final String NS = "urn:care:service:";

    /** 拼错退款凭证的关联列时，不能把这份关系表当作有效配置。 */
    @Test
    void brokenJoin() throws IOException {
        Model model = load();
        try {
            model.getResource(NS + "paidBy")
                    .addProperty(
                            model.createProperty(NS + "join"),
                            "claim.id=refund_transfer.missing_id");
            assertThrows(IllegalArgumentException.class, () -> new BusinessSchema(model));
        } finally {
            model.close();
        }
    }

    /** 有资料编号却没有声明来源时，不能继续生成退款的核查清单。 */
    @Test
    void noSource() throws IOException {
        Model model = load();
        try {
            model.getResource(NS + "REFUND_HISTORY").removeAll(model.createProperty(NS + "source"));
            assertThrows(IllegalArgumentException.class, () -> new BusinessSchema(model));
        } finally {
            model.close();
        }
    }

    /** 每个测试重新读取文件，避免某条错误配置影响其他用例。 */
    private Model load() throws IOException {
        Model model = ModelFactory.createDefaultModel();
        try (InputStream in = new ClassPathResource("ontology/business.ttl").getInputStream()) {
            model.read(in, null, "TTL");
            return model;
        }
    }
}
