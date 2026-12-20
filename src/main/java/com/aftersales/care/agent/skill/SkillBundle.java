package com.aftersales.care.agent.skill;

import com.aftersales.care.agent.harness.AgentRelease;
import io.agentscope.core.skill.repository.FileSystemSkillRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** 本次对话使用的技能名称和文件位置。技能内容来自选定的助手版本。 */
public record SkillBundle(String name, FileSystemSkillRepository repository) {
    /**
     * 把选定版本的技能写入本次对话的临时目录。SDK 只从这个目录加载技能。
     *
     * @return 技能名称和读取该技能的文件仓库
     * @throws IOException 无法创建目录或写入技能说明
     */
    public static SkillBundle install(Path work, AgentRelease release) throws IOException {
        boolean care = "care".equals(release.code()), report = "insights".equals(release.code());
        String skill = care ? "intake" : report ? "portfolio" : "guide";
        Path directory = work.resolve("bundle");
        Path file = directory.resolve(skill).resolve("SKILL.md");
        Files.createDirectories(file.getParent());
        Files.writeString(file, release.skill());
        return new SkillBundle(skill, new FileSystemSkillRepository(directory, false, "release"));
    }
}
