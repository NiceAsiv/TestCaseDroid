package TestCaseDroid.config;

import org.objectweb.asm.ClassReader;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Normalizes user-supplied classpath entries so selecting a project root
 * (e.g. {@code MyProject}), a build directory (e.g. {@code MyProject/target}),
 * a package subdirectory (e.g. {@code target/classes/com/foo}), or a
 * {@code .class}/{@code .jar} file always resolves to the true bytecode root
 * rather than producing prefixed bogus class names like {@code classes.com.Foo}.
 */
public final class ClasspathResolver {
    private ClasspathResolver() {
    }

    public static String normalizeClassPathString(String rawClassPath) {
        List<String> resolved = resolveEntries(rawClassPath);
        return String.join(File.pathSeparator, resolved);
    }

    public static List<String> resolveEntries(String rawClassPath) {
        if (rawClassPath == null || rawClassPath.trim().isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> resolved = new LinkedHashSet<>();
        for (String token : rawClassPath.split(Pattern.quote(File.pathSeparator))) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            File file = new File(trimmed);
            if (!file.exists()) {
                throw new IllegalArgumentException("Class path entry does not exist: " + trimmed);
            }
            resolved.addAll(resolveSingleEntry(file));
        }
        return new ArrayList<>(resolved);
    }

    private static List<String> resolveSingleEntry(File entry) {
        File abs = entry.getAbsoluteFile();
        String lowerName = abs.getName().toLowerCase(Locale.ROOT);

        // 1. Archive (.jar / .war / .zip / .apk) -> use directly
        if (abs.isFile()) {
            if (lowerName.endsWith(".class")) {
                File inferred = inferPackageRootFromClassFile(abs);
                return Collections.singletonList(inferred != null
                        ? inferred.getAbsolutePath() : abs.getParentFile().getAbsolutePath());
            }
            return Collections.singletonList(abs.getPath());
        }

        // 2. Common project / build output directories selected by users in file choosers:
        //    - <project>/target/classes
        //    - <target>/classes
        //    - <project>/build/classes/java/main
        //    - <build>/classes/java/main
        //    - <project>/out/production/classes
        String[] preferredSubRoots = new String[]{
                "target" + File.separator + "classes",
                "classes" + File.separator + "java" + File.separator + "main",
                "build" + File.separator + "classes" + File.separator + "java" + File.separator + "main",
                "out" + File.separator + "production" + File.separator + "classes",
                "BOOT-INF" + File.separator + "classes",
                "WEB-INF" + File.separator + "classes",
                "classes"
        };
        for (String sub : preferredSubRoots) {
            File candidate = new File(abs, sub);
            if (candidate.isDirectory() && containsAnyClassFile(candidate.toPath(), 8)) {
                return Collections.singletonList(candidate.getAbsolutePath());
            }
        }

        // 3. Inspect the first .class file found inside the directory via ASM ClassReader
        //    to infer the exact package root (handles both parent dirs and sub-package dirs!).
        File firstClass = findFirstClassFile(abs.toPath(), 10);
        if (firstClass != null) {
            File root = inferPackageRootFromClassFile(firstClass);
            if (root != null && root.isDirectory()) {
                return Collections.singletonList(root.getAbsolutePath());
            }
        }

        // 4. Directory of .jar files (e.g. a lib/ folder without .class files)
        File[] jars = abs.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".jar"));
        if (jars != null && jars.length > 0 && firstClass == null) {
            List<String> jarPaths = new ArrayList<>();
            for (File jar : jars) {
                jarPaths.add(jar.getAbsolutePath());
            }
            Collections.sort(jarPaths);
            return jarPaths;
        }

        return Collections.singletonList(abs.getPath());
    }

    static File inferPackageRootFromClassFile(File classFile) {
        try (FileInputStream in = new FileInputStream(classFile)) {
            ClassReader reader = new ClassReader(in);
            String internalName = reader.getClassName(); // e.g. "TestCaseDroid/test/CFG"
            if (internalName == null || internalName.isEmpty()) {
                return classFile.getParentFile();
            }
            String[] segments = internalName.split("/");
            File current = classFile;
            // Walk up (segments.length) levels: 1 for SimpleName.class + (segments.length - 1) packages
            for (int i = 0; i < segments.length && current != null; i++) {
                current = current.getParentFile();
            }
            return current;
        } catch (Exception ignored) {
            return classFile.getParentFile();
        }
    }

    private static boolean containsAnyClassFile(Path dir, int maxDepth) {
        return findFirstClassFile(dir, maxDepth) != null;
    }

    private static File findFirstClassFile(Path root, int maxDepth) {
        final File[] found = new File[1];
        try {
            Files.walkFileTree(root, Collections.emptySet(), maxDepth, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
                    if (".git".equals(name) || "node_modules".equals(name) || ".idea".equals(name)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    String fn = file.getFileName().toString();
                    if (fn.endsWith(".class") && !"module-info.class".equals(fn) && !"package-info.class".equals(fn)) {
                        found[0] = file.toFile();
                        return FileVisitResult.TERMINATE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            return null;
        }
        return found[0];
    }
}
