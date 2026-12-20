package com.aftersales.care;

import static org.junit.jupiter.api.Assertions.*;

import com.aftersales.care.application.aftersales.CaseService;
import com.aftersales.care.application.aftersales.OpenCase;
import com.aftersales.care.application.complaint.ClaimAction;
import com.aftersales.care.application.complaint.ClaimService;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** 让两个线程同时提交，各自使用独立事务，模拟两人同时办理的情况。测试只写入专用内存库。 */
@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:concurrent;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "care.job-delay=360000",
            "care.master-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        })
class ConcurrentIntakeTest {
    @Autowired CaseService cases;
    @Autowired ClaimService claims;
    @Autowired JdbcTemplate db;
    private final Actor customer = new Actor("client", "华东钣金", "customer");

    /** 同时提交相同申请只生成一张服务单，同时撤销时也只能有一次成功。 */
    @Test
    void sameRequestHasOneReceiptAndOnlyOneWithdrawalCommits() throws Exception {
        OpenCase form = new OpenCase("LH-003", "等待技术排查", List.of("维修"), "concurrent-001");
        List<String> receipts = race(() -> cases.open(customer, form));
        assertEquals(receipts.getFirst(), receipts.getLast());
        assertEquals(
                1,
                db.queryForObject(
                        "select count(*) from service_case where request_id=?",
                        Integer.class,
                        form.requestId()));
        String claim = receipts.getFirst() + "-维修";
        List<Boolean> committed =
                race(
                        () -> {
                            try {
                                claims.act(customer, claim, new ClaimAction("撤回", "排查后恢复正常", 0));
                                return true;
                            } catch (IllegalArgumentException stale) {
                                assertTrue(stale.getMessage().contains("已变更"));
                                return false;
                            }
                        });
        assertNotEquals(committed.getFirst(), committed.getLast());
        assertEquals(
                1,
                db.queryForObject(
                        "select count(*) from case_event where claim_id=? and action='撤回'",
                        Integer.class,
                        claim));
    }

    private static <T> List<T> race(Callable<T> operation) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<T> task =
                () -> {
                    start.await(5, TimeUnit.SECONDS);
                    return operation.call();
                };
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<T> first = pool.submit(task);
            Future<T> second = pool.submit(task);
            return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        }
    }
}
