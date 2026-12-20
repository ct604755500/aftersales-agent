package com.aftersales.care.api.aftersales;

import com.aftersales.care.application.aftersales.EvidenceFile;
import com.aftersales.care.application.aftersales.EvidenceService;
import com.aftersales.care.application.aftersales.LinkOrder;
import com.aftersales.care.domain.identity.Actor;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 处理售后材料的上传和下载。只有能查看对应申请的用户才能访问附件。 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class EvidenceController {
    private final EvidenceService service;

    /** 按时间列出用户有权查看的各项申请的办理记录。 */
    @GetMapping("/progress")
    public List<Map<String, Object>> progress(@SessionAttribute Actor actor) {
        return service.progress(actor);
    }

    /** 查看一项申请对应的订单、已上传的材料和还缺哪些材料。 */
    @GetMapping("/claims/{id}/evidence")
    public Map<String, Object> list(@SessionAttribute Actor actor, @PathVariable String id) {
        return service.preflight(actor, id);
    }

    /** 为暂时没有订单的申请补选设备。保存前还要核对所属企业、重复申请和页面上的版本号。 */
    @PostMapping("/claims/{id}/order")
    public void link(
            @SessionAttribute Actor actor,
            @PathVariable String id,
            @Valid @RequestBody LinkOrder input) {
        service.link(actor, id, input);
    }

    /**
     * 读取用户上传的文件，交给售后服务检查格式、保存内容并记录上传人。
     *
     * @throws IOException 无法读取上传的文件
     */
    @PostMapping("/claims/{id}/evidence")
    public void upload(
            @SessionAttribute Actor actor,
            @PathVariable String id,
            @RequestParam String category,
            @RequestParam org.springframework.web.multipart.MultipartFile file)
            throws IOException {
        service.upload(actor, id, category, file.getBytes());
    }

    /** 检查用户能否查看这项申请，再让浏览器下载附件，避免把文件内容当作网页执行。 */
    @GetMapping("/evidence/{id}")
    public ResponseEntity<byte[]> download(@SessionAttribute Actor actor, @PathVariable String id) {
        EvidenceFile file = service.file(actor, id);
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=evidence." + file.suffix())
                .contentType(org.springframework.http.MediaType.APPLICATION_OCTET_STREAM)
                .body(file.content());
    }
}
