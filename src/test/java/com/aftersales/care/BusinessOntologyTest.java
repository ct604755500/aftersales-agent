package com.aftersales.care;

import static org.junit.jupiter.api.Assertions.*;

import com.aftersales.care.application.aftersales.CaseService;
import com.aftersales.care.application.aftersales.OpenCase;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.ontology.mapping.BusinessGraph;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** 用迁移后的独立测试库核对本体与实际保存的售后数据。 */
@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:care;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "care.job-delay=360000",
            "care.master-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        })
@Transactional
class BusinessOntologyTest {
    @Autowired BusinessGraph graph;
    @Autowired JdbcTemplate db;
    @Autowired CaseService cases;

    /** 同一张单可以既要求复核报价，又投诉收费。只有投诉才有投诉类别。 */
    @Test
    void distinguishBillingReviewFromComplaint() {
        assertEquals("FeeReview", graph.route("费用复核").object());
        assertEquals("ComplaintCase", graph.route("投诉").object());
        Actor customer = new Actor("client", "华东钣金", "customer");
        String id =
                cases.open(
                        customer,
                        new OpenCase(
                                null, "请复核报价，也要投诉收费", List.of("费用复核", "投诉"), "ontology-fees-1"));
        assertEquals(
                List.of("投诉"),
                db.queryForList(
                        "select c.kind from claim c join complaint_detail d on d.claim_id=c.id where c.case_id=? and d.category='费用争议'",
                        String.class,
                        id));
        assertEquals(
                2,
                db.queryForObject("select count(*) from claim where case_id=?", Integer.class, id));
    }

    /** 按工作人员接口实际返回的内容，逐列对照 Flyway 创建的表，避免本体继续引用已改名的列。 */
    @Test
    void mapRealBusinessTables() {
        JsonNode view = new ObjectMapper().valueToTree(graph.describe());
        JsonNode concepts = view.required("concepts");
        HashSet<String> existing =
                new HashSet<>(
                        db.queryForList(
                                "select lower(table_name) || '.' || lower(column_name) from information_schema.columns where table_schema=current_schema",
                                String.class));
        Map<String, String> required =
                Map.ofEntries(
                        Map.entry("Enterprise", "customer_account.id"),
                                Map.entry("Contact", "customer_contact.account_id"),
                        Map.entry("SalesOrder", "sales_order.sale_no"),
                                Map.entry("OrderLine", "sales_item.device"),
                        Map.entry("Equipment", "equipment.id"),
                                Map.entry("ServiceCase", "service_case.id"),
                        Map.entry("RepairRequest", "claim.kind"),
                                Map.entry("RefundRequest", "claim.kind"),
                        Map.entry("ExchangeRequest", "claim.kind"),
                                Map.entry("ComplaintCase", "claim.kind"),
                        Map.entry("WorkOrder", "repair_order.claim_id"),
                                Map.entry("Engineer", "field_engineer.id"),
                        Map.entry("RepairResult", "repair_result.work_id"),
                                Map.entry("Handling", "complaint_action.id"),
                        Map.entry("Escalation", "complaint_action.level_no"),
                                Map.entry("RefundReview", "refund_decision.stage"),
                        Map.entry("RefundTransfer", "refund_transfer.reference_no"),
                                Map.entry("FollowUp", "followup_result.rating"),
                        Map.entry("Evidence", "service_attachment.claim_id"),
                                Map.entry("Event", "case_event.claim_id"));
        required.forEach(
                (name, column) ->
                        assertTrue(
                                strings(concepts.required(name), "columns").contains(column),
                                name));
        for (JsonNode concept : concepts) {
            for (String column : strings(concept, "columns"))
                assertTrue(existing.contains(column), column);
        }
        assertEquals(Set.of("claim.kind=费用复核"), strings(concepts.required("FeeReview"), "matches"));
        assertEquals(
                Set.of("complaint_detail.category=费用争议"),
                strings(concepts.required("FeeComplaint"), "matches"));
        assertEquals(
                Set.of("ComplaintCase"), strings(concepts.required("FeeComplaint"), "parents"));
        assertEquals(
                Set.of("RefundRequest", "RefundReview", "RefundTransfer"),
                strings(view.required("facts").required("REFUND_HISTORY"), "sources"));
        assertTrue(graph.route("退款").facts().contains("REFUND_HISTORY"));
    }

    /** 从服务单能找到申请和客户联系人。审批和实际到账必须分别查证。 */
    @Test
    void keepBusinessLinks() {
        JsonNode view = new ObjectMapper().valueToTree(graph.describe());
        JsonNode relations = view.required("relations");
        assertEquals(
                Set.of("service_case.id=claim.case_id"),
                strings(relations.required("contains"), "joins"));
        assertEquals(
                Set.of(
                        "service_case.id=service_profile.case_id",
                        "service_profile.contact_id=customer_contact.id",
                        "customer_contact.account_id=customer_account.id",
                        "customer_account.company=service_case.company"),
                strings(relations.required("caseContact"), "joins"));
        assertTrue(
                strings(relations.required("relatesTo"), "joins")
                        .contains("customer_account.company=service_case.company"));
        assertEquals(
                Set.of("claim.id=refund_decision.claim_id"),
                strings(relations.required("reviewedBy"), "joins"));
        assertEquals(
                Set.of("claim.id=refund_transfer.claim_id"),
                strings(relations.required("paidBy"), "joins"));
        assertEquals("WorkOrder", relations.required("dispatchedAs").required("to").asText());
        assertEquals("RepairResult", relations.required("records").required("to").asText());
        assertEquals("Application", relations.required("originatesFrom").required("to").asText());
        assertEquals(
                Set.of("complaint_action.action=升级"),
                strings(view.required("concepts").required("Escalation"), "matches"));
    }

    /** 同一对象的字段在 RDF 中没有先后顺序，比较时只看内容。 */
    private static Set<String> strings(JsonNode node, String field) {
        Set<String> result = new HashSet<>();
        for (JsonNode item : node.required(field)) result.add(item.asText());
        return result;
    }
}
