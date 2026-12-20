package com.aftersales.care.architecture;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.doctree.DocCommentTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.util.DocTrees;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePathScanner;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

/** 检查开发者在主源码中写出的方法和构造器是否都有说明。编译器和 Lombok 自动生成的方法不参与检查。 */
class MethodDocumentationTest {
    /** 用 Java 编译器确认每段注释究竟写给哪个方法，避免把类说明或方法体内的备注当成方法文档。 */
    @Test
    void declaredMethodsHaveDocumentation() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        ArrayList<String> missing = new ArrayList<String>();
        try (Stream<Path> paths = Files.walk(Path.of("src/main/java"));
                StandardJavaFileManager manager =
                        compiler.getStandardFileManager(
                                null, Locale.ROOT, StandardCharsets.UTF_8)) {
            List<Path> sources = paths.filter(path -> path.toString().endsWith(".java")).toList();
            assertTrue(!sources.isEmpty(), "没有找到主源码");
            JavacTask task =
                    (JavacTask)
                            compiler.getTask(
                                    null,
                                    manager,
                                    null,
                                    List.of("-proc:none"),
                                    null,
                                    manager.getJavaFileObjectsFromPaths(sources));
            DocTrees docs = DocTrees.instance(task);
            for (CompilationUnitTree unit : task.parse()) {
                new TreePathScanner<Void, Void>() {
                    @Override
                    public Void visitMethod(MethodTree method, Void unused) {
                        DocCommentTree comment = docs.getDocCommentTree(getCurrentPath());
                        if (comment == null || comment.getFullBody().isEmpty()) {
                            long offset = docs.getSourcePositions().getStartPosition(unit, method);
                            missing.add(
                                    unit.getSourceFile().getName()
                                            + ":"
                                            + unit.getLineMap().getLineNumber(offset)
                                            + " "
                                            + method.getName());
                        }
                        return super.visitMethod(method, unused);
                    }
                }.scan(unit, null);
            }
        }
        assertTrue(missing.isEmpty(), () -> "缺少方法 Javadoc 正文\n" + String.join("\n", missing));
    }
}
