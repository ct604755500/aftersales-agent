package com.aftersales.care.memory.extraction;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.application.aftersales.ServiceEvidenceRepository;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.memory.longterm.LongTermMemory;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/** 经主管核对后，把结案过程按设备保存到长期记忆，供以后处理同一台设备的问题时参考。 */
@Service
@RequiredArgsConstructor
public class MemoryArchiver {
    private final ServiceEvidenceRepository queue;
    private final ArchiveRepository repository;
    private final LongTermMemory memory;
    private final Environment env;

    /** 把已完成申请的操作和时间整理成结案记录。未确认设备归属时停止归档，避免写进其他设备的目录。 */
    public void archive(Actor actor, String claim) {
        actor.requireAdmin();
        check(env.getProperty("app.openviking.enabled", Boolean.class, false), "未连接 OpenViking");
        Map<String, Object> row = repository.completed(claim);
        check(row.get("device") != null, "请先核对设备");
        List<Map<String, Object>> history = repository.timeline(claim);
        String body = "已结案的" + row.get("kind") + "服务，事件时间线 " + history;
        String file =
                UUID.nameUUIDFromBytes(
                                (claim + ":" + row.get("revision"))
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                        + ".md";
        memory.archive(row.get("device").toString(), file, body);
        check(
                queue.mark(
                        claim, actor.name(), "ARCHIVED", ((Number) row.get("revision")).intValue()),
                "归档期间申请已改变，请核对");
    }
}
