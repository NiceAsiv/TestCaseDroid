package TestCaseDroid.utils;

import lombok.extern.slf4j.Slf4j;
import soot.Scene;
import soot.SootClass;
import soot.SootMethod;

import java.util.ArrayList;
import java.util.List;

@Slf4j
public class SootUtils {
    public static final String SYNTHETIC_HARNESS_CLASS = "TestCaseDroid.__SyntheticEntryHarness__";
    public static ArrayList<String> excludeClassesList = addExcludeClassesList();

    /**
     * Check if a method is excluded
     *
     * @param method the method to check
     * @return true if the method is not excluded, false otherwise
     */
    public static boolean isNotExcludedMethod(SootMethod method) {
        if (method == null || method.getDeclaringClass() == null) {
            return false;
        }
        return isNotExcludedClassName(method.getDeclaringClass().getName());
    }

    public static boolean isNotExcludedClassName(String declaringClassName) {
        if (declaringClassName == null || declaringClassName.isEmpty()) {
            return false;
        }
        if (isSyntheticHarnessClass(declaringClassName)) {
            return false;
        }
        for (String s : excludeClassesList) {
            String prefix = s.endsWith(".*") ? s.substring(0, s.length() - 2) : s;
            if (declaringClassName.startsWith(prefix)) {
                return false;
            }
        }
        return true;
    }

    public static boolean isSyntheticHarnessClass(String className) {
        return SYNTHETIC_HARNESS_CLASS.equals(className);
    }

    public static boolean isUserApplicationClass(SootClass sootClass) {
        return sootClass != null
                && sootClass.isApplicationClass()
                && !sootClass.isJavaLibraryClass()
                && !isSyntheticHarnessClass(sootClass.getName());
    }

    /**
     * Get the list of excluded classes
     *
     * @return the list of excluded classes
     */
    protected static ArrayList<String> addExcludeClassesList() {
        if (excludeClassesList == null) {
            excludeClassesList = new ArrayList<>();
            excludeClassesList.add("java.*");
            excludeClassesList.add("sun.*");
            excludeClassesList.add("com.sun.*");
            excludeClassesList.add("javax.*");
            excludeClassesList.add("jdk.*");
            excludeClassesList.add("org.xml.*");
            excludeClassesList.add("org.w3c.*");
        }
        return excludeClassesList;
    }

    /**
     * Set the entry points for the analysis.
     *
     * @param tgtClass       the target class
     * @param entryMethodSig the entry method signatures
     */
    public static void setEntryPoints(String tgtClass, String... entryMethodSig) {
        if (tgtClass == null || tgtClass.trim().isEmpty()) {
            throw new IllegalArgumentException("Target class must not be blank");
        }
        try {
            List<SootMethod> entryPoints = new ArrayList<>();
            if (entryMethodSig.length == 1) {
                System.out.printf("Add %d method in %s as entrypoint!%n", entryMethodSig.length, tgtClass);
            } else {
                System.out.printf("Add %d methods in %s as entrypoint!%n", entryMethodSig.length, tgtClass);
            }

            Scene.v().loadClass(tgtClass, SootClass.BODIES);
            for (String methodSig : entryMethodSig) {
                SootMethod entryPoint = Scene.v().getMethod(methodSig);
                entryPoints.add(entryPoint);
            }
            Scene.v().setEntryPoints(entryPoints);

            System.out.print(VisualizeUtils.TextColor.GREEN.getCode());
            for (SootMethod m : entryPoints) {
                System.out.printf("    %s is set as an entrypoint!%n", m.getSignature());
            }
            reportSootEntryPointsInfo();
        } catch (RuntimeException e) {
            log.error("Failed to set Soot entry points. Check the class and method signatures.", e);
            throw new IllegalArgumentException(
                    "Failed to set Soot entry points for " + tgtClass + ": " + e.getMessage(), e);
        }
    }

    public static void setEntryPoints(String tgtClass, Boolean setAll) {
        try {
            SootClass sc = Scene.v().loadClass(tgtClass, SootClass.BODIES);
            if (sc.getMethods().size() == 1) {
                System.out.printf("Add all method in %s as entrypoint!%n", tgtClass);
            } else {
                System.out.printf("Add all methods in %s as entrypoint!%n", tgtClass);
            }

            if (Boolean.TRUE.equals(setAll)) {
                List<SootMethod> entryPoints = new ArrayList<>();
                for (SootMethod method : sc.getMethods()) {
                    if (method.isConcrete()) {
                        entryPoints.add(method);
                    }
                }
                Scene.v().setEntryPoints(entryPoints);
                System.out.print(VisualizeUtils.TextColor.GREEN.getCode());
                for (SootMethod m : entryPoints) {
                    System.out.printf("    %s is set as an entrypoint!%n", m.getSignature());
                }
                reportSootEntryPointsInfo();
            }
        } catch (RuntimeException e) {
            log.error("Failed to set Soot entry points for {}: {}", tgtClass, e.getMessage(), e);
            throw new IllegalArgumentException(
                    "Failed to set Soot entry points for " + tgtClass + ": " + e.getMessage(), e);
        }
    }

    public static Boolean isApplicationClass(String tgtClass) {
        System.out.println("--------------------------------");
        SootClass sc = Scene.v().getSootClass(tgtClass);
        System.out.printf("The target class %s is an %s class, loaded with %d methods! %n",
                sc.getName(), sc.isApplicationClass() ? "Application" : "Library", sc.getMethodCount());
        System.out.println("--------------------------------");
        return sc.isApplicationClass();
    }

    public static void reportSootApplicationClassInfo() {
        int classIndex = 0;
        System.out.println("--------------------------------");
        for (SootClass sc : Scene.v().getApplicationClasses()) {
            if (!isUserApplicationClass(sc)) {
                continue;
            }
            classIndex++;
            int methodIndex = 0;
            System.out.printf(
                    "[%d] The class %s is an application class, loaded with %d methods! Methods are as followed:%n",
                    classIndex, sc.getName(), sc.getMethodCount());
            for (SootMethod m : sc.getMethods()) {
                methodIndex++;
                System.out.printf("    Method %d: %s%n", methodIndex, m.getSignature());
            }
        }
        System.out.println("--------------------------------");
    }

    public static void reportSootEntryPointsInfo() {
        System.out.print(VisualizeUtils.TextColor.RESET.getCode());
        int index = 0;
        System.out.println("--------------------------------");
        if (Scene.v().getEntryPoints().size() == 1) {
            System.out.println("Current entrypoint is:");
        } else {
            System.out.println("Current entrypoint are:");
        }

        for (SootMethod m : Scene.v().getEntryPoints()) {
            index++;
            System.out.printf("[%d] %s%n", index, m.getSignature());
        }
        System.out.println("--------------------------------");
    }
}
