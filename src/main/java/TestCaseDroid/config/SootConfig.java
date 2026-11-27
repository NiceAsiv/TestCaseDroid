package TestCaseDroid.config;

import TestCaseDroid.utils.SootUtils;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import soot.ArrayType;
import soot.BooleanType;
import soot.ByteType;
import soot.CharType;
import soot.DoubleType;
import soot.FloatType;
import soot.G;
import soot.Hierarchy;
import soot.IntType;
import soot.Local;
import soot.LongType;
import soot.Modifier;
import soot.PackManager;
import soot.PrimType;
import soot.RefType;
import soot.Scene;
import soot.ShortType;
import soot.SootClass;
import soot.SootMethod;
import soot.Type;
import soot.UnitPatchingChain;
import soot.Value;
import soot.VoidType;
import soot.jimple.DoubleConstant;
import soot.jimple.FloatConstant;
import soot.jimple.IntConstant;
import soot.jimple.Jimple;
import soot.jimple.JimpleBody;
import soot.jimple.LongConstant;
import soot.jimple.NullConstant;
import soot.options.Options;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Creates an isolated Soot scene for one static analysis run.
 *
 * <p>Soot stores analysis state in global singletons. Every setup starts with
 * {@link G#reset()} under a class-level lock so concurrent requests never
 * corrupt {@link Scene}. When pointer/type-based call-graph algorithms
 * ({@code Spark}, {@code VTA}, {@code RTA}) are used on non-static or
 * reference-parameterized entry methods, a temporary synthetic harness
 * allocates concrete receivers/arguments so virtual dispatch on {@code this}
 * and parameters is resolved Soundly instead of producing an empty graph.</p>
 */
@Setter
@Getter
@Slf4j
public class SootConfig {
    private static final String JVM_CLASS_PATH = System.getProperty("java.class.path", "");
    private static final int MAX_SYNTHETIC_SUBTYPES = 8;

    private String callGraphAlgorithm = "CHA";

    public void setupSoot(String className, Boolean constructCallGraph) {
        setupSoot(className, constructCallGraph, null, Collections.emptyList());
    }

    public void setupSoot(String className, Boolean constructCallGraph, String classesPath) {
        setupSoot(className, constructCallGraph, classesPath, Collections.emptyList());
    }

    /**
     * Configures Soot for a whole workspace (classes directory / JARs) without
     * requiring a single entry class. All concrete application methods (or all
     * {@code main} methods when none are specified) act as analysis roots.
     */
    public void setupWorkspaceSoot(String classesPath,
                                   boolean constructCallGraph,
                                   Collection<String> entryMethodSignatures) {
        if (classesPath == null || classesPath.trim().isEmpty()) {
            throw new IllegalArgumentException("The workspace class path must not be blank");
        }
        synchronized (SootConfig.class) {
            G.reset();
            configureOptions(classesPath);
            Scene.v().loadNecessaryClasses();

            List<SootMethod> entryPoints = resolveWorkspaceEntryPoints(entryMethodSignatures);
            runCallGraphIfRequested(Boolean.TRUE.equals(constructCallGraph), entryPoints);
        }
    }

    /**
     * Configures Soot and, when requested, builds a call graph rooted at the
     * supplied entry method signatures. If no signatures are supplied, the
     * class's {@code main} method is preferred; classes without a main method
     * use all of their concrete methods as analysis roots.
     */
    public void setupSoot(String className, Boolean constructCallGraph, String classesPath,
                          Collection<String> entryMethodSignatures) {
        if (className == null || className.trim().isEmpty()) {
            if (classesPath != null && !classesPath.trim().isEmpty()) {
                setupWorkspaceSoot(classesPath, Boolean.TRUE.equals(constructCallGraph), entryMethodSignatures);
                return;
            }
            throw new IllegalArgumentException("The entry class must not be blank");
        }

        synchronized (SootConfig.class) {
            G.reset();
            configureOptions(classesPath);

            SootClass appClass = Scene.v().loadClassAndSupport(className.trim());
            appClass.setApplicationClass();
            Scene.v().loadNecessaryClasses();

            // When classesPath is omitted (e.g. unit tests running on JVM classpath),
            // promote sibling classes in the same package prefix to application classes
            // so interprocedural analyses can traverse across helper classes.
            if (classesPath == null || classesPath.trim().isEmpty()) {
                promoteSamePackageClasses(appClass);
            }

            List<SootMethod> entryPoints = resolveEntryPoints(appClass, entryMethodSignatures);
            runCallGraphIfRequested(Boolean.TRUE.equals(constructCallGraph), entryPoints);
        }
    }

    private void runCallGraphIfRequested(boolean constructCallGraph, List<SootMethod> entryPoints) {
        if (!entryPoints.isEmpty()) {
            Scene.v().setEntryPoints(entryPoints);
        }
        if (!constructCallGraph) {
            return;
        }

        String algorithm = normalizedAlgorithm();
        configureCallGraphAlgorithm(algorithm);

        SootClass syntheticHarness = null;
        if (needsAllocationHarness(algorithm, entryPoints)) {
            syntheticHarness = installSyntheticHarness(entryPoints);
        }

        try {
            PackManager.v().runPacks();
        } finally {
            if (syntheticHarness != null) {
                syntheticHarness.setLibraryClass();
                if (!entryPoints.isEmpty()) {
                    Scene.v().setEntryPoints(entryPoints);
                }
            }
        }
    }

    private void configureOptions(String classesPath) {
        Options.v().set_prepend_classpath(true);
        Options.v().set_whole_program(true);
        Options.v().set_allow_phantom_refs(true);
        Options.v().set_keep_line_number(true);
        Options.v().set_output_format(Options.output_format_none);
        Options.v().setPhaseOption("jb", "use-original-names:true");
        // Preserve dead local stores in Jimple so CFG & dataflow analyses
        // faithfully reflect bytecode statements rather than optimizing them away.
        Options.v().setPhaseOption("jb.rua", "off");
        Options.v().setPhaseOption("jb.dae", "off");
        Options.v().setPhaseOption("jb.ule", "off");
        Options.v().setPhaseOption("jb.cp-ule", "off");
        Options.v().set_exclude(SootUtils.excludeClassesList);
        Options.v().set_no_bodies_for_excluded(true);

        List<String> inputEntries = splitClassPath(classesPath);
        if (!inputEntries.isEmpty()) {
            for (String entry : inputEntries) {
                if (!new File(entry).exists()) {
                    throw new IllegalArgumentException("Class path entry does not exist: " + entry);
                }
            }
            Options.v().set_process_dir(inputEntries);
        }

        Set<String> completeClassPath = new LinkedHashSet<>(inputEntries);
        completeClassPath.addAll(splitClassPath(JVM_CLASS_PATH));
        if (!completeClassPath.isEmpty()) {
            Options.v().set_soot_classpath(String.join(File.pathSeparator, completeClassPath));
        }
    }

    private static void promoteSamePackageClasses(SootClass rootClass) {
        String pkg = rootClass.getPackageName();
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        String topPrefix = pkg.contains(".") ? pkg.substring(0, pkg.indexOf('.')) : pkg;
        List<SootClass> snapshot = new ArrayList<>(Scene.v().getClasses());
        for (SootClass candidate : snapshot) {
            if (!candidate.isJavaLibraryClass()
                    && SootUtils.isNotExcludedClassName(candidate.getName())
                    && candidate.getName().startsWith(topPrefix + ".")) {
                candidate.setApplicationClass();
            }
        }
    }

    private List<SootMethod> resolveEntryPoints(SootClass appClass, Collection<String> signatures) {
        List<SootMethod> explicit = resolveExplicitSignatures(signatures);
        if (!explicit.isEmpty()) {
            return explicit;
        }

        for (SootMethod method : appClass.getMethods()) {
            if (method.isMain()) {
                Scene.v().setMainClass(appClass);
                return Collections.singletonList(method);
            }
        }
        List<SootMethod> result = new ArrayList<>();
        for (SootMethod method : appClass.getMethods()) {
            if (method.isConcrete()) {
                result.add(method);
            }
        }
        return result;
    }

    private List<SootMethod> resolveWorkspaceEntryPoints(Collection<String> signatures) {
        List<SootMethod> explicit = resolveExplicitSignatures(signatures);
        if (!explicit.isEmpty()) {
            return explicit;
        }

        List<SootMethod> mains = new ArrayList<>();
        List<SootMethod> publicMethods = new ArrayList<>();
        List<SootMethod> allConcrete = new ArrayList<>();
        for (SootClass sc : Scene.v().getApplicationClasses()) {
            if (!SootUtils.isUserApplicationClass(sc)) {
                continue;
            }
            for (SootMethod method : sc.getMethods()) {
                if (!method.isConcrete()) {
                    continue;
                }
                allConcrete.add(method);
                if (method.isMain()) {
                    mains.add(method);
                }
                if (method.isPublic() && !method.isConstructor() && !method.isStaticInitializer()) {
                    publicMethods.add(method);
                }
            }
        }
        if (!publicMethods.isEmpty()) {
            List<SootMethod> combined = new ArrayList<>(mains);
            for (SootMethod m : publicMethods) {
                if (!combined.contains(m)) {
                    combined.add(m);
                }
            }
            return combined;
        }
        return !mains.isEmpty() ? mains : allConcrete;
    }

    private List<SootMethod> resolveExplicitSignatures(Collection<String> signatures) {
        List<SootMethod> result = new ArrayList<>();
        if (signatures != null) {
            for (String signature : signatures) {
                if (signature != null && !signature.trim().isEmpty()) {
                    String trimmed = signature.trim();
                    if (trimmed.startsWith("<") && trimmed.contains(":")) {
                        String ownerClass = trimmed.substring(1, trimmed.indexOf(':')).trim();
                        if (!ownerClass.isEmpty()) {
                            SootClass sc = Scene.v().loadClassAndSupport(ownerClass);
                            sc.setApplicationClass();
                        }
                    }
                    SootMethod method = Scene.v().getMethod(trimmed);
                    method.getDeclaringClass().setApplicationClass();
                    result.add(method);
                }
            }
        }
        return result;
    }

    private String normalizedAlgorithm() {
        String algorithm = callGraphAlgorithm == null
                ? "CHA"
                : callGraphAlgorithm.trim().toUpperCase(Locale.ROOT);
        switch (algorithm) {
            case "CHA":
            case "SPARK":
            case "VTA":
            case "RTA":
                return algorithm;
            default:
                throw new IllegalArgumentException(
                        "Unknown call graph algorithm '" + callGraphAlgorithm
                                + "'. Supported values: CHA, Spark, VTA, RTA");
        }
    }

    private void configureCallGraphAlgorithm(String algorithm) {
        switch (algorithm) {
            case "CHA":
                Options.v().setPhaseOption("cg.cha", "on");
                break;
            case "SPARK":
                Options.v().setPhaseOption("cg.spark", "on");
                Options.v().setPhaseOption("cg.spark", "on-fly-cg:true");
                break;
            case "VTA":
                Options.v().setPhaseOption("cg.spark", "on");
                Options.v().setPhaseOption("cg.spark", "vta:true");
                break;
            case "RTA":
                Options.v().setPhaseOption("cg.spark", "on");
                Options.v().setPhaseOption("cg.spark", "rta:true");
                Options.v().setPhaseOption("cg.spark", "on-fly-cg:false");
                break;
            default:
                throw new IllegalArgumentException("Unsupported algorithm: " + algorithm);
        }
    }

    private static boolean needsAllocationHarness(String algorithm, List<SootMethod> entryPoints) {
        if ("CHA".equals(algorithm) || entryPoints.isEmpty()) {
            return false;
        }
        for (SootMethod method : entryPoints) {
            if (!method.isStatic()) {
                return true;
            }
            for (Type paramType : method.getParameterTypes()) {
                if (!(paramType instanceof PrimType) && !isStringArrayMainArg(method, paramType)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isStringArrayMainArg(SootMethod method, Type paramType) {
        return method.isMain() && paramType instanceof ArrayType;
    }

    /**
     * Synthesizes a minimal entry harness that instantiates receivers and
     * reference parameters for non-static/parameterized entry points so
     * Spark/VTA/RTA have concrete allocation sites to propagate.
     */
    private static SootClass installSyntheticHarness(List<SootMethod> entryPoints) {
        SootClass harnessClass = new SootClass(
                SootUtils.SYNTHETIC_HARNESS_CLASS, Modifier.PUBLIC | Modifier.FINAL);
        harnessClass.setSuperclass(Scene.v().getSootClass("java.lang.Object"));
        Scene.v().addClass(harnessClass);
        harnessClass.setApplicationClass();

        SootMethod harnessMethod = new SootMethod(
                "main",
                Collections.singletonList(ArrayType.v(RefType.v("java.lang.String"), 1)),
                VoidType.v(),
                Modifier.PUBLIC | Modifier.STATIC);
        harnessClass.addMethod(harnessMethod);

        JimpleBody body = Jimple.v().newBody(harnessMethod);
        harnessMethod.setActiveBody(body);
        UnitPatchingChain units = body.getUnits();

        Local argsLocal = Jimple.v().newLocal("args", ArrayType.v(RefType.v("java.lang.String"), 1));
        body.getLocals().add(argsLocal);
        units.add(Jimple.v().newIdentityStmt(
                argsLocal,
                Jimple.v().newParameterRef(ArrayType.v(RefType.v("java.lang.String"), 1), 0)));

        int localCounter = 0;
        for (SootMethod entry : entryPoints) {
            if (entry.isConcrete()) {
                try {
                    entry.retrieveActiveBody();
                } catch (RuntimeException ignored) {
                    // Phantom or unverifiable body is skipped gracefully.
                }
            }
            List<Value> argValues = new ArrayList<>();
            for (Type paramType : entry.getParameterTypes()) {
                Value argVal = synthesizeValueForType(body, units, paramType, localCounter++);
                argValues.add(argVal);
            }

            if (entry.isStatic()) {
                units.add(Jimple.v().newInvokeStmt(
                        Jimple.v().newStaticInvokeExpr(entry.makeRef(), argValues)));
            } else {
                List<SootClass> receiverClasses = resolveConcreteClasses(entry.getDeclaringClass());
                for (SootClass receiverClass : receiverClasses) {
                    Local receiver = allocateInstance(body, units, receiverClass, "r_recv_" + (localCounter++));
                    if (entry.isConstructor() || entry.isPrivate()) {
                        units.add(Jimple.v().newInvokeStmt(
                                Jimple.v().newSpecialInvokeExpr(receiver, entry.makeRef(), argValues)));
                    } else if (entry.getDeclaringClass().isInterface()) {
                        units.add(Jimple.v().newInvokeStmt(
                                Jimple.v().newInterfaceInvokeExpr(receiver, entry.makeRef(), argValues)));
                    } else {
                        units.add(Jimple.v().newInvokeStmt(
                                Jimple.v().newVirtualInvokeExpr(receiver, entry.makeRef(), argValues)));
                    }
                }
            }
        }

        units.add(Jimple.v().newReturnVoidStmt());
        Scene.v().setEntryPoints(Collections.singletonList(harnessMethod));
        return harnessClass;
    }

    private static Value synthesizeValueForType(JimpleBody body,
                                                UnitPatchingChain units,
                                                Type type,
                                                int index) {
        if (type instanceof IntType || type instanceof ShortType
                || type instanceof ByteType || type instanceof BooleanType
                || type instanceof CharType) {
            return IntConstant.v(0);
        }
        if (type instanceof LongType) {
            return LongConstant.v(0L);
        }
        if (type instanceof FloatType) {
            return FloatConstant.v(0.0f);
        }
        if (type instanceof DoubleType) {
            return DoubleConstant.v(0.0d);
        }
        if (type instanceof ArrayType) {
            ArrayType arrayType = (ArrayType) type;
            Local arr = Jimple.v().newLocal("r_arr_" + index, arrayType);
            body.getLocals().add(arr);
            units.add(Jimple.v().newAssignStmt(
                    arr, Jimple.v().newNewArrayExpr(arrayType.baseType, IntConstant.v(1))));
            return arr;
        }
        if (type instanceof RefType) {
            RefType refType = (RefType) type;
            SootClass sc = refType.getSootClass();
            if (sc != null && !sc.isPhantom()) {
                List<SootClass> candidates = resolveConcreteClasses(sc);
                if (!candidates.isEmpty()) {
                    SootClass chosen = candidates.get(0);
                    return allocateInstance(body, units, chosen, "r_arg_" + index);
                }
            }
        }
        return NullConstant.v();
    }

    private static Local allocateInstance(JimpleBody body,
                                          UnitPatchingChain units,
                                          SootClass concreteClass,
                                          String localName) {
        RefType refType = concreteClass.getType();
        Local local = Jimple.v().newLocal(localName, refType);
        body.getLocals().add(local);
        units.add(Jimple.v().newAssignStmt(local, Jimple.v().newNewExpr(refType)));
        SootMethod noArgInit = concreteClass.getMethodUnsafe("void <init>()");
        if (noArgInit != null) {
            units.add(Jimple.v().newInvokeStmt(
                    Jimple.v().newSpecialInvokeExpr(local, noArgInit.makeRef())));
        }
        return local;
    }

    private static List<SootClass> resolveConcreteClasses(SootClass baseClass) {
        if (baseClass == null || baseClass.isPhantom()) {
            return Collections.emptyList();
        }
        if (baseClass.isConcrete()) {
            return Collections.singletonList(baseClass);
        }
        List<SootClass> result = new ArrayList<>();
        try {
            Hierarchy hierarchy = Scene.v().getActiveHierarchy();
            List<SootClass> candidates = baseClass.isInterface()
                    ? hierarchy.getImplementersOf(baseClass)
                    : hierarchy.getSubclassesOf(baseClass);
            for (SootClass candidate : candidates) {
                if (candidate.isConcrete() && SootUtils.isUserApplicationClass(candidate)) {
                    result.add(candidate);
                    if (result.size() >= MAX_SYNTHETIC_SUBTYPES) {
                        break;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Fall back to empty list if hierarchy cannot resolve phantom types.
        }
        return result;
    }

    public static List<String> splitClassPath(String classPath) {
        return ClasspathResolver.resolveEntries(classPath);
    }
}
