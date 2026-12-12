package TestCaseDroid.visualization;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/** Keep the shaded application and its dependencies out of the example analysis scope. */
public final class ExampleWorkspace {
    private static Path jar;

    private ExampleWorkspace() {}

    public static synchronized Path open() throws IOException {
        if (jar != null && Files.isRegularFile(jar)) return jar;
        Path file = Files.createTempFile("TestCaseDroid-examples-", ".jar");
        file.toFile().deleteOnExit();
        try (JarOutputStream archive = new JarOutputStream(Files.newOutputStream(file))) {
            for (String name : List.of(
                    "callgraph/CallGraphExamples", "callgraph/CallGraphExamples$Service",
                    "callgraph/CallGraphExamples$PrimaryService", "callgraph/CallGraphExamples$SecondaryService",
                    "callgraph/StaticAnalysisFixtures", "callgraph/StaticAnalysisFixtures$Worker",
                    "callgraph/StaticAnalysisFixtures$WorkerImpl", "callgraph/StaticAnalysisFixtures$UnusedWorkerImpl",
                    "MultilevelCall/Book", "MultilevelCall/Library", "MultilevelCall/LibraryService",
                    "MultilevelCall/LibraryApplication")) {
                String resource = "TestCaseDroid/test/" + name + ".class";
                try (InputStream data = ExampleWorkspace.class.getResourceAsStream("/" + resource)) {
                    if (data == null) throw new IOException("Missing example class " + resource);
                    archive.putNextEntry(new JarEntry(resource));
                    data.transferTo(archive);
                    archive.closeEntry();
                }
            }
        }
        jar = file;
        return jar;
    }
}
