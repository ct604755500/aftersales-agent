package com.aftersales.care.infrastructure.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/** 一次助手运行专用的临时目录。退出时清理本轮文件，后续对话从保存的记录恢复。 */
public record RunWorkspace(Path path) implements AutoCloseable {
    /** 在配置好的工作目录下，为本次提问新建一个独立的临时目录。 */
    public static RunWorkspace create(Path parent) throws IOException {
        Files.createDirectories(parent);
        return new RunWorkspace(Files.createTempDirectory(parent, "care-run-"));
    }

    /** 先删除本次运行生成的文件和子目录，最后删除临时目录本身，避免留下指令和技能文件。 */
    public void close() throws IOException {
        try (Stream<Path> paths = Files.walk(path)) {
            for (Path item : paths.sorted(Comparator.reverseOrder()).toList())
                Files.deleteIfExists(item);
        }
    }
}
