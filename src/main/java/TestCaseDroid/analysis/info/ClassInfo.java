package TestCaseDroid.analysis.info;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure static-analysis summary of a Java class extracted from Soot without
 * loading or instantiating target classes in the host JVM.
 */
@Setter
@Getter
public class ClassInfo {
    private String packageName;
    private String className;
    private String shortName;
    private String modifiers;
    private String superClassName;
    private List<String> interfaces = new ArrayList<>();
    private boolean interfaceClass;
    private boolean abstractClass;
    private boolean enumClass;
    private Map<String, String> classFields = new LinkedHashMap<>();
    private Map<String, String> classMethods = new LinkedHashMap<>();
    private Map<String, String> classMethodBodies = new LinkedHashMap<>();
    private List<FieldDetail> fieldDetails = new ArrayList<>();
    private List<MethodInfo> methodDetails = new ArrayList<>();

    public ClassInfo(String className) {
        this.className = className;
        int dot = className == null ? -1 : className.lastIndexOf('.');
        this.packageName = dot > 0 ? className.substring(0, dot) : "";
        this.shortName = dot >= 0 && className != null ? className.substring(dot + 1) : className;
    }

    public void addField(String fieldSignature, String fieldSummary) {
        this.classFields.put(fieldSignature, fieldSummary);
    }

    public void addFieldDetail(FieldDetail detail) {
        this.fieldDetails.add(detail);
    }

    public void addMethod(String methodKey, String methodSignature) {
        this.classMethods.put(methodKey, methodSignature);
    }

    public void addMethodBody(String methodKey, String methodBody) {
        this.classMethodBodies.put(methodKey, methodBody);
    }

    public void addMethodDetail(MethodInfo detail) {
        this.methodDetails.add(detail);
    }

    public List<FieldDetail> getFieldDetails() {
        return Collections.unmodifiableList(fieldDetails);
    }

    public List<MethodInfo> getMethodDetails() {
        return Collections.unmodifiableList(methodDetails);
    }

    @Override
    public String toString() {
        StringBuilder out = new StringBuilder();
        out.append("Class: ").append(className).append('\n');
        out.append("Package: ").append(packageName).append('\n');
        if (modifiers != null && !modifiers.isEmpty()) {
            out.append("Modifiers: ").append(modifiers).append('\n');
        }
        if (superClassName != null && !superClassName.isEmpty()) {
            out.append("Superclass: ").append(superClassName).append('\n');
        }
        if (!interfaces.isEmpty()) {
            out.append("Interfaces: ").append(String.join(", ", interfaces)).append('\n');
        }
        out.append("Fields (").append(fieldDetails.size()).append("):\n");
        for (FieldDetail field : fieldDetails) {
            out.append("  - ").append(field.getSignature());
            if (field.getConstantValue() != null) {
                out.append(" = ").append(field.getConstantValue());
            }
            out.append('\n');
        }
        out.append("Methods (").append(methodDetails.size()).append("):\n");
        for (MethodInfo method : methodDetails) {
            out.append("  - ").append(method.getSignature())
                    .append(" [units=").append(method.getUnitCount())
                    .append(", cc=").append(method.getCyclomaticComplexity())
                    .append("]\n");
        }
        return out.toString();
    }

    @Getter
    public static final class FieldDetail {
        private final String name;
        private final String type;
        private final String modifiers;
        private final String signature;
        private final String constantValue;
        private final boolean staticField;

        public FieldDetail(String name,
                           String type,
                           String modifiers,
                           String signature,
                           String constantValue,
                           boolean staticField) {
            this.name = name;
            this.type = type;
            this.modifiers = modifiers;
            this.signature = signature;
            this.constantValue = constantValue;
            this.staticField = staticField;
        }
    }
}
