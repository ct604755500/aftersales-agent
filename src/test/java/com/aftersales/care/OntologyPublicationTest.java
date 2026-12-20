package com.aftersales.care;

import static org.junit.jupiter.api.Assertions.*;

import com.aftersales.care.application.aftersales.CaseService;
import com.aftersales.care.application.aftersales.OpenCase;
import com.aftersales.care.application.conversation.TaskPlanner;
import com.aftersales.care.application.ontology.OntologyRepository;
import com.aftersales.care.application.ontology.OntologyService;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.ontology.model.IntentPlan;
import com.aftersales.care.ontology.model.OntologyRule;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.vocabulary.RDFS;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:care;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "care.job-delay=360000",
            "care.master-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        })
@Transactional
class OntologyPublicationTest {
    @Autowired OntologyService service;
    @Autowired OntologyRepository repository;
    @Autowired TaskPlanner planner;
    @Autowired CaseService cases;
    private final Actor staff = new Actor("service", "售后服务中心", "staff");
    private final Actor admin = new Actor("admin", "售后服务中心", "admin");
    private final Actor tech = new Actor("technical", "售后服务中心", "technical");
    private final Actor client = new Actor("client", "华东钣金", "customer");

    private String id() {
        return UUID.randomUUID().toString();
    }

    private OntologyRule state(String name, String... actions) {
        return new OntologyRule("STATE", name, name, "", "", List.of(), Set.of(actions));
    }

    private String propose(Actor author, OntologyRule rule) {
        String id = id();
        service.save(author, id, service.current().revision(), 0, rule, "流程调整");
        service.submit(author, id, 1);
        return id;
    }

    private IntentPlan plan() {
        return planner.plan(client, "请撤回维修", List.of(), "LH-003", List.of());
    }

    @Test
    void publishedStateChangesOnlySubsequentSuggestions() {
        cases.open(client, new OpenCase("LH-003", "维修", List.of("维修"), "ontology-001"));
        OntologyRule original = service.current().states().get("待受理");
        assertTrue(original.actions().contains("CANCEL"));
        String id = propose(staff, state("待受理", "REMIND"));
        IntentPlan before = plan();
        assertEquals(
                "待确认",
                before.tasks().stream()
                        .filter(t -> t.action().equals("CANCEL"))
                        .findFirst()
                        .orElseThrow()
                        .status());
        service.review(tech, id, 1, true, "限制撤回建议");
        IntentPlan after = plan();
        assertEquals(
                "不可执行",
                after.tasks().stream()
                        .filter(t -> t.action().equals("CANCEL"))
                        .findFirst()
                        .orElseThrow()
                        .status());
        assertEquals(before.ontologyRevision() + 1, after.ontologyRevision());
        assertTrue(service.current().permits("待受理", "QUERY"));
        service.review(tech, propose(admin, original), 1, true, "恢复之前的规则");
        assertEquals(original, service.current().states().get("待受理"));
        assertEquals(before.ontologyRevision() + 2, service.current().revision());
    }

    @Test
    void authorAndReviewerAreIndependentAndRejectionsStayVisible() {
        String id = id();
        OntologyRule rule = state("待回电", "REMIND");
        assertThrows(IllegalArgumentException.class, () -> service.view(client));
        assertThrows(
                IllegalArgumentException.class, () -> service.save(tech, id, 0, 0, rule, "新增"));
        service.save(admin, id, 0, 0, rule, "新增");
        service.save(admin, id, 0, 0, rule, "新增");
        assertEquals(1, repository.find(id).orElseThrow().draftRevision());
        assertTrue(repository.history(staff.name(), false).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> service.submit(staff, id, 1));
        service.save(admin, id, 0, 1, rule, "补充业务依据");
        assertThrows(IllegalArgumentException.class, () -> service.submit(admin, id, 1));
        service.submit(admin, id, 2);
        assertThrows(
                IllegalArgumentException.class, () -> service.save(admin, id, 0, 2, rule, "修改"));
        assertThrows(
                IllegalArgumentException.class, () -> service.review(admin, id, 2, true, "同意"));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.review(new Actor("admin", "售后服务中心", "technical"), id, 2, true, "同意"));
        assertThrows(IllegalArgumentException.class, () -> service.review(tech, id, 1, true, "同意"));
        service.review(tech, id, 2, false, "需确认流程");
        assertThrows(
                IllegalArgumentException.class, () -> service.review(tech, id, 2, true, "再次操作"));
        assertEquals("REJECTED", repository.find(id).orElseThrow().status());
        assertFalse(service.current().states().containsKey("待回电"));
        service.review(tech, propose(staff, rule), 1, true, "同意");
        assertTrue(service.current().permits("待回电", "REMIND"));
    }

    @Test
    void pendingCompetingVersionsCannotOverwritePublishedRelation() {
        OntologyRule original = service.current().relations().get("hasContact");
        OntologyRule a =
                new OntologyRule(
                        "RELATION",
                        "hasContact",
                        "业务联系人",
                        original.from(),
                        original.to(),
                        original.joins(),
                        Set.of());
        OntologyRule b =
                new OntologyRule(
                        "RELATION",
                        "hasContact",
                        "常用联系人",
                        original.from(),
                        original.to(),
                        original.joins(),
                        Set.of());
        String first = propose(staff, a), second = propose(admin, b);
        assertEquals(original, service.current().relations().get("hasContact"));
        service.review(tech, first, 1, true, "同意");
        assertThrows(
                IllegalArgumentException.class, () -> service.review(tech, second, 1, true, "同意"));
        assertThrows(
                IllegalArgumentException.class, () -> service.review(tech, first, 1, true, "再试"));
        assertEquals(a, service.current().relations().get("hasContact"));
        service.review(tech, second, 1, false, "请基于新版再提");
        assertEquals(1, service.current().revision());
    }

    @Test
    void newRelationsUseDeclaredColumnsAndCannotGrantExtraActions() {
        String id = id();
        OntologyRule invalid =
                new OntologyRule(
                        "RELATION",
                        "rel-" + id,
                        "联络",
                        "Enterprise",
                        "Contact",
                        List.of("customer_account.id=unknown.name"),
                        Set.of());
        assertThrows(
                IllegalArgumentException.class, () -> service.save(staff, id, 0, 0, invalid, "测试"));
        assertThrows(IllegalArgumentException.class, () -> propose(staff, state("待审批", "CANCEL")));
        assertThrows(IllegalArgumentException.class, () -> propose(admin, state("待审核", "PAY")));
        OntologyRule rule =
                new OntologyRule(
                        "RELATION",
                        "rel-" + id,
                        "联络",
                        "Enterprise",
                        "Contact",
                        List.of("customer_account.id=customer_contact.account_id"),
                        Set.of());
        service.save(staff, id, 0, 0, rule, "业务联络");
        service.submit(staff, id, 1);
        service.review(tech, id, 1, true, "确认");
        assertEquals(rule, service.current().relations().get(rule.key()));
        assertThrows(
                IllegalArgumentException.class,
                () -> propose(admin, service.current().relations().get("hasContact").retirement()));
        String remove = propose(admin, rule.retirement());
        assertTrue(service.current().relations().containsKey(rule.key()));
        service.review(tech, remove, 1, true, "同意停用");
        assertFalse(service.current().relations().containsKey(rule.key()));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.save(staff, id(), 0, 0, state("待回电"), "旧窗口"));
    }

    @Test
    void exportContainsOnlyPublishedRulesAndKeepsSharedStatusDefinitionsSeparate()
            throws Exception {
        service.review(tech, propose(staff, state("待审批", "REMIND")), 1, true, "核准");
        OntologyRule before = service.current().relations().get("hasContact");
        service.review(
                tech,
                propose(
                        admin,
                        new OntologyRule(
                                "RELATION",
                                "hasContact",
                                "服务联系人",
                                before.from(),
                                before.to(),
                                before.joins(),
                                Set.of())),
                1,
                true,
                "核准");
        propose(admin, state("待回电", "SUPPLEMENT"));
        assertThrows(IllegalArgumentException.class, () -> service.export(client, 2));
        assertThrows(IllegalArgumentException.class, () -> service.export(tech, 1));
        Model model = ModelFactory.createDefaultModel();
        String ns = "urn:care:service:";
        try {
            model.read(new ByteArrayInputStream(service.export(staff, 2)), null, "TTL");
            assertEquals(
                    "服务联系人",
                    model.getResource(ns + "hasContact")
                            .getRequiredProperty(RDFS.label)
                            .getString());
            assertTrue(model.contains(null, model.getProperty(ns + "route"), "进度"));
            assertFalse(model.contains(null, model.getProperty(ns + "label"), "待回电"));
            assertTrue(
                    model.listResourcesWithProperty(model.getProperty(ns + "label"), "外部审批中")
                            .next()
                            .hasProperty(model.getProperty(ns + "allows"), "SUPPLEMENT"));
            assertFalse(
                    model.listResourcesWithProperty(model.getProperty(ns + "label"), "待审批")
                            .next()
                            .hasProperty(model.getProperty(ns + "allows"), "SUPPLEMENT"));
        } finally {
            model.close();
        }
    }
}
