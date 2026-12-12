package TestCaseDroid.analysis.info;

import TestCaseDroid.config.SootConfig;
import TestCaseDroid.utils.SootUtils;
import lombok.Getter;
import soot.Modifier;
import soot.Scene;
import soot.SootClass;
import soot.SootMethod;
import soot.Type;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Indexes all application packages, classes, and methods in a classes directory
 * or JAR archive so CLI and GUI users can browse and search targets without
 * hand-writing Soot signatures.
 */
public final class WorkspaceScanner {
    private WorkspaceScanner() {
    }

    public static WorkspaceIndex scan(String classesPath) {
        long startNanos = System.nanoTime();
        SootConfig config = new SootConfig();
        config.setupWorkspaceSoot(classesPath, false, Collections.emptyList());

        Map<String, List<ClassSummary>> byPackage = new LinkedHashMap<>();
        List<ClassSummary> allClasses = new ArrayList<>();
        List<MethodSummary> allMethods = new ArrayList<>();

        List<SootClass> loadedClasses = new ArrayList<>(Scene.v().getApplicationClasses());
        loadedClasses.sort(Comparator.comparing(SootClass::getName));

        for (SootClass sc : loadedClasses) {
            if (!SootUtils.isUserApplicationClass(sc)) {
                continue;
            }
            String pkg = sc.getPackageName();
            if (pkg == null || pkg.isEmpty()) {
                pkg = "(default)";
            }
            List<MethodSummary> methods = new ArrayList<>();
            for (SootMethod m : sc.getMethods()) {
                List<String> params = new ArrayList<>();
                for (Type t : m.getParameterTypes()) {
                    params.add(t.toString());
                }
                String ideaMethodName = m.isConstructor() ? sc.getShortJavaStyleName() : m.getName();
                String ideaRef = sc.getName() + "#" + ideaMethodName
                        + "(" + String.join(", ", params) + ")";
                MethodSummary ms = new MethodSummary(
                        sc.getName(),
                        sc.getShortName(),
                        pkg,
                        m.getName(),
                        m.getSignature(),
                        m.getSubSignature(),
                        ideaRef,
                        m.getReturnType().toString(),
                        params,
                        Modifier.toString(m.getModifiers()).trim(),
                        m.isConcrete(),
                        m.isStatic(),
                        m.isPublic(),
                        m.isConstructor(),
                        m.isStaticInitializer(),
                        m.isMain());
                methods.add(ms);
                allMethods.add(ms);
            }
            methods.sort(Comparator.comparing(MethodSummary::isConstructor)
                    .thenComparing(MethodSummary::getMethodName)
                    .thenComparingInt(m -> m.getParameterTypes().size())
                    .thenComparing(MethodSummary::getSignature));

            String superName = sc.hasSuperclass() ? sc.getSuperclass().getName() : "";
            List<String> interfaces = new ArrayList<>();
            for (SootClass iface : sc.getInterfaces()) {
                interfaces.add(iface.getName());
            }
            ClassSummary cs = new ClassSummary(
                    sc.getName(),
                    sc.getShortName(),
                    pkg,
                    Modifier.toString(sc.getModifiers()).trim(),
                    superName,
                    interfaces,
                    sc.isInterface(),
                    sc.isAbstract(),
                    sc.isEnum(),
                    sc.getFieldCount(),
                    methods);
            allClasses.add(cs);
            byPackage.computeIfAbsent(pkg, ignored -> new ArrayList<>()).add(cs);
        }

        List<PackageSummary> packages = new ArrayList<>();
        List<String> sortedPkgNames = new ArrayList<>(byPackage.keySet());
        Collections.sort(sortedPkgNames);
        for (String pkg : sortedPkgNames) {
            packages.add(new PackageSummary(pkg, byPackage.get(pkg)));
        }

        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        return new WorkspaceIndex(classesPath, packages, allClasses, allMethods, elapsedMs);
    }

    public static List<PresetCase> builtInPresets() {
        String ex = "TestCaseDroid.test.callgraph.CallGraphExamples";
        return Collections.unmodifiableList(Arrays.asList(
                new PresetCase(
                        "Diamond Call Graph",
                        "3 distinct call paths merging at shared() before reaching diamondSink()",
                        ex,
                        "<" + ex + ": void diamondEntry()>",
                        "<" + ex + ": void diamondSink()>",
                        "CHA"),
                new PresetCase(
                        "Argument origins",
                        "Compare a forwarded entry argument and a constant at the same sink",
                        "TestCaseDroid.test.callgraph.StaticAnalysisFixtures",
                        "<TestCaseDroid.test.callgraph.StaticAnalysisFixtures: void httpControllerEntry(java.lang.String)>",
                        "<TestCaseDroid.test.callgraph.StaticAnalysisFixtures: void dangerSqlSink(java.lang.String)>",
                        "CHA"),
                new PresetCase(
                        "Interface Dispatch (CHA vs Spark)",
                        "Compare conservative CHA against precise Spark/RTA/VTA on polymorphic dispatch",
                        "TestCaseDroid.test.callgraph.StaticAnalysisFixtures",
                        "<TestCaseDroid.test.callgraph.StaticAnalysisFixtures: void polymorphicDispatchEntry()>",
                        "<TestCaseDroid.test.callgraph.StaticAnalysisFixtures: void workerImplSink()>",
                        "Spark"),
                new PresetCase(
                        "Mutual Recursion & Cycle Exit",
                        "Bounded cycle recursiveA <-> recursiveB with exit to recursiveSink()",
                        ex,
                        "<" + ex + ": void recursiveEntry()>",
                        "<" + ex + ": void recursiveSink()>",
                        "CHA"),
                new PresetCase(
                        "CFG Loop & Branch Analysis",
                        "Intra-procedural control flow, live variables, and reaching definitions on cfgEntry(int)",
                        ex,
                        "<" + ex + ": void cfgEntry(int)>",
                        "<" + ex + ": void cfgSink()>",
                        "CHA"),
                new PresetCase(
                        "Multilevel Library Service",
                        "Object-oriented multi-class service call chain across LibraryApplication -> LibraryService -> Library",
                        "TestCaseDroid.test.MultilevelCall.LibraryApplication",
                        "<TestCaseDroid.test.MultilevelCall.LibraryApplication: void main(java.lang.String[])>",
                        "<TestCaseDroid.test.MultilevelCall.Library: java.util.List searchByTitle(java.lang.String)>",
                        "Spark")));
    }

    @Getter
    public static final class WorkspaceIndex {
        private final String classesPath;
        private final List<PackageSummary> packages;
        private final List<ClassSummary> classes;
        private final List<MethodSummary> methods;
        private final long scanDurationMs;

        public WorkspaceIndex(String classesPath,
                              List<PackageSummary> packages,
                              List<ClassSummary> classes,
                              List<MethodSummary> methods,
                              long scanDurationMs) {
            this.classesPath = classesPath;
            this.packages = Collections.unmodifiableList(new ArrayList<>(packages));
            this.classes = Collections.unmodifiableList(new ArrayList<>(classes));
            this.methods = Collections.unmodifiableList(new ArrayList<>(methods));
            this.scanDurationMs = scanDurationMs;
        }

        public List<MethodSummary> searchMethods(String query) {
            if (query == null || query.trim().isEmpty()) {
                return methods;
            }
            String q = query.trim().toLowerCase(Locale.ROOT);
            List<MethodSummary> matches = new ArrayList<>();
            for (MethodSummary m : methods) {
                if (m.getMethodName().toLowerCase(Locale.ROOT).contains(q)
                        || m.getClassName().toLowerCase(Locale.ROOT).contains(q)
                        || m.getIdeaReference().toLowerCase(Locale.ROOT).contains(q)
                        || m.getSignature().toLowerCase(Locale.ROOT).contains(q)) {
                    matches.add(m);
                }
            }
            return matches;
        }

        public ClassSummary findClass(String className) {
            for (ClassSummary c : classes) {
                if (c.getClassName().equals(className)) {
                    return c;
                }
            }
            return null;
        }
    }

    @Getter
    public static final class PackageSummary {
        private final String packageName;
        private final List<ClassSummary> classes;

        public PackageSummary(String packageName, List<ClassSummary> classes) {
            this.packageName = packageName;
            this.classes = Collections.unmodifiableList(new ArrayList<>(classes));
        }

        @Override
        public String toString() {
            return packageName + " (" + classes.size() + ")";
        }
    }

    @Getter
    public static final class ClassSummary {
        private final String className;
        private final String shortName;
        private final String packageName;
        private final String modifiers;
        private final String superClassName;
        private final List<String> interfaces;
        private final boolean interfaceClass;
        private final boolean abstractClass;
        private final boolean enumClass;
        private final int fieldCount;
        private final List<MethodSummary> methods;

        public ClassSummary(String className,
                            String shortName,
                            String packageName,
                            String modifiers,
                            String superClassName,
                            List<String> interfaces,
                            boolean interfaceClass,
                            boolean abstractClass,
                            boolean enumClass,
                            int fieldCount,
                            List<MethodSummary> methods) {
            this.className = className;
            this.shortName = shortName;
            this.packageName = packageName;
            this.modifiers = modifiers;
            this.superClassName = superClassName;
            this.interfaces = Collections.unmodifiableList(new ArrayList<>(interfaces));
            this.interfaceClass = interfaceClass;
            this.abstractClass = abstractClass;
            this.enumClass = enumClass;
            this.fieldCount = fieldCount;
            this.methods = Collections.unmodifiableList(new ArrayList<>(methods));
        }

        public String getKindBadge() {
            if (interfaceClass) {
                return "I";
            }
            if (enumClass) {
                return "E";
            }
            if (abstractClass) {
                return "A";
            }
            return "C";
        }

        @Override
        public String toString() {
            return shortName;
        }
    }

    @Getter
    public static final class MethodSummary {
        private final String className;
        private final String classShortName;
        private final String packageName;
        private final String methodName;
        private final String signature;
        private final String subSignature;
        private final String ideaReference;
        private final String returnType;
        private final List<String> parameterTypes;
        private final String modifiers;
        private final boolean concrete;
        private final boolean staticMethod;
        private final boolean publicMethod;
        private final boolean constructor;
        private final boolean staticInitializer;
        private final boolean mainMethod;

        public MethodSummary(String className,
                             String classShortName,
                             String packageName,
                             String methodName,
                             String signature,
                             String subSignature,
                             String ideaReference,
                             String returnType,
                             List<String> parameterTypes,
                             String modifiers,
                             boolean concrete,
                             boolean staticMethod,
                             boolean publicMethod,
                             boolean constructor,
                             boolean staticInitializer,
                             boolean mainMethod) {
            this.className = className;
            this.classShortName = classShortName;
            this.packageName = packageName;
            this.methodName = methodName;
            this.signature = signature;
            this.subSignature = subSignature;
            this.ideaReference = ideaReference;
            this.returnType = returnType;
            this.parameterTypes = Collections.unmodifiableList(new ArrayList<>(parameterTypes));
            this.modifiers = modifiers;
            this.concrete = concrete;
            this.staticMethod = staticMethod;
            this.publicMethod = publicMethod;
            this.constructor = constructor;
            this.staticInitializer = staticInitializer;
            this.mainMethod = mainMethod;
        }

        public String getCompactLabel() {
            List<String> shortParams = new ArrayList<>();
            for (String p : parameterTypes) {
                int dot = p.lastIndexOf('.');
                shortParams.add(dot >= 0 ? p.substring(dot + 1) : p);
            }
            int retDot = returnType.lastIndexOf('.');
            String shortRet = retDot >= 0 ? returnType.substring(retDot + 1) : returnType;
            return methodName + "(" + String.join(", ", shortParams) + ") : " + shortRet;
        }

        @Override
        public String toString() {
            return getCompactLabel();
        }
    }

    @Getter
    public static final class PresetCase {
        private final String title;
        private final String description;
        private final String entryClass;
        private final String sourceMethodSignature;
        private final String targetMethodSignature;
        private final String recommendedAlgorithm;

        public PresetCase(String title,
                          String description,
                          String entryClass,
                          String sourceMethodSignature,
                          String targetMethodSignature,
                          String recommendedAlgorithm) {
            this.title = title;
            this.description = description;
            this.entryClass = entryClass;
            this.sourceMethodSignature = sourceMethodSignature;
            this.targetMethodSignature = targetMethodSignature;
            this.recommendedAlgorithm = recommendedAlgorithm;
        }

        @Override
        public String toString() {
            return title;
        }
    }
}
