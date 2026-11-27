package TestCaseDroid.analysis.info;

import TestCaseDroid.config.SootConfig;
import lombok.extern.slf4j.Slf4j;
import soot.Body;
import soot.Modifier;
import soot.Scene;
import soot.SootClass;
import soot.SootField;
import soot.SootMethod;
import soot.Type;
import soot.Unit;
import soot.jimple.IfStmt;
import soot.jimple.SwitchStmt;
import soot.tagkit.ConstantValueTag;
import soot.tagkit.DoubleConstantValueTag;
import soot.tagkit.FloatConstantValueTag;
import soot.tagkit.IntegerConstantValueTag;
import soot.tagkit.LongConstantValueTag;
import soot.tagkit.StringConstantValueTag;
import soot.tagkit.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure static extractor for Java class structure, fields, constant values,
 * method signatures, Jimple IR bodies, and basic complexity metrics.
 *
 * <p>Unlike earlier versions that used {@code Class.forName().newInstance()},
 * this implementation operates exclusively on Soot's scene so external JARs can
 * be inspected safely without executing target constructors.</p>
 */
@Slf4j
public class ClassInfoExtractor {

    public static ClassInfo extractClassInfo(String className) {
        return extractClassInfo(className, null);
    }

    public static ClassInfo extractClassInfo(String className, String classPath) {
        if (className == null || className.trim().isEmpty()) {
            throw new IllegalArgumentException("Class name must not be blank");
        }
        SootConfig sootConfig = new SootConfig();
        sootConfig.setupSoot(className.trim(), false, classPath);
        return extractFromLoadedClass(Scene.v().getSootClass(className.trim()));
    }

    public static ClassInfo extractFromLoadedClass(SootClass sootClass) {
        if (sootClass == null) {
            throw new IllegalArgumentException("SootClass must not be null");
        }
        ClassInfo info = new ClassInfo(sootClass.getName());
        info.setPackageName(sootClass.getPackageName());
        info.setModifiers(Modifier.toString(sootClass.getModifiers()).trim());
        info.setInterfaceClass(sootClass.isInterface());
        info.setAbstractClass(sootClass.isAbstract());
        info.setEnumClass(sootClass.isEnum());

        if (sootClass.hasSuperclass()) {
            info.setSuperClassName(sootClass.getSuperclass().getName());
        }
        List<String> interfaces = new ArrayList<>();
        for (SootClass iface : sootClass.getInterfaces()) {
            interfaces.add(iface.getName());
        }
        info.setInterfaces(interfaces);

        for (SootField field : sootClass.getFields()) {
            String constantValue = extractConstantValue(field);
            String modifiers = Modifier.toString(field.getModifiers()).trim();
            String summary = (modifiers.isEmpty() ? "" : modifiers + " ")
                    + field.getType() + " " + field.getName()
                    + (constantValue != null ? " = " + constantValue : "");
            info.addField(field.getSignature(), summary);
            info.addFieldDetail(new ClassInfo.FieldDetail(
                    field.getName(),
                    field.getType().toString(),
                    modifiers,
                    field.getSignature(),
                    constantValue,
                    field.isStatic()));
        }

        for (SootMethod method : sootClass.getMethods()) {
            MethodInfo methodInfo = buildMethodInfo(sootClass, method);
            info.addMethodDetail(methodInfo);
            info.addMethod(method.getSubSignature(), method.getSignature());
            if (!methodInfo.getJimpleBody().isEmpty()) {
                info.addMethodBody(method.getSubSignature(), methodInfo.getJimpleBody());
            }
        }
        return info;
    }

    private static MethodInfo buildMethodInfo(SootClass sootClass, SootMethod method) {
        List<String> params = new ArrayList<>();
        for (Type paramType : method.getParameterTypes()) {
            params.add(paramType.toString());
        }
        String modifiers = Modifier.toString(method.getModifiers()).trim();
        int sourceLine = method.getJavaSourceStartLineNumber();
        int unitCount = 0;
        int branchCount = 0;
        int cyclomatic = 1;
        String jimple = "";

        if (method.isConcrete()) {
            try {
                Body body = method.retrieveActiveBody();
                jimple = body.toString();
                unitCount = body.getUnits().size();
                for (Unit unit : body.getUnits()) {
                    if (sourceLine <= 0 && unit.getJavaSourceStartLineNumber() > 0) {
                        sourceLine = unit.getJavaSourceStartLineNumber();
                    }
                    if (unit instanceof IfStmt) {
                        branchCount++;
                        cyclomatic++;
                    } else if (unit instanceof SwitchStmt) {
                        SwitchStmt sw = (SwitchStmt) unit;
                        branchCount += sw.getTargets().size();
                        cyclomatic += sw.getTargets().size();
                    }
                }
                cyclomatic += body.getTraps().size();
            } catch (RuntimeException e) {
                log.debug("Could not retrieve Jimple body for {}: {}",
                        method.getSignature(), e.getMessage());
            }
        }

        return new MethodInfo(
                sootClass.getName(),
                method.getName(),
                method.getSignature(),
                method.getSubSignature(),
                method.getReturnType().toString(),
                params,
                modifiers,
                method.isStatic(),
                method.isConcrete(),
                method.isConstructor(),
                method.isMain(),
                sourceLine,
                unitCount,
                branchCount,
                cyclomatic,
                jimple);
    }

    private static String extractConstantValue(SootField field) {
        for (Tag tag : field.getTags()) {
            if (tag instanceof StringConstantValueTag) {
                return "\"" + ((StringConstantValueTag) tag).getStringValue() + "\"";
            }
            if (tag instanceof IntegerConstantValueTag) {
                return Integer.toString(((IntegerConstantValueTag) tag).getIntValue());
            }
            if (tag instanceof LongConstantValueTag) {
                return Long.toString(((LongConstantValueTag) tag).getLongValue()) + "L";
            }
            if (tag instanceof FloatConstantValueTag) {
                return Float.toString(((FloatConstantValueTag) tag).getFloatValue()) + "f";
            }
            if (tag instanceof DoubleConstantValueTag) {
                return Double.toString(((DoubleConstantValueTag) tag).getDoubleValue());
            }
            if (tag instanceof ConstantValueTag) {
                return tag.toString();
            }
        }
        return null;
    }

    public static void runAnalysis(String className) {
        System.out.println(extractClassInfo(className));
    }

    public static void runAnalysis(String className, String classPath) {
        System.out.println(extractClassInfo(className, classPath));
    }

    public static void main(String[] args) {
        runAnalysis("TestCaseDroid.test.callgraph.CallGraphExamples", "target/classes");
    }
}
