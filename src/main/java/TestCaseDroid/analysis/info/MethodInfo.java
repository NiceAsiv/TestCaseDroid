package TestCaseDroid.analysis.info;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Static metadata and complexity metrics for a single {@code SootMethod}.
 */
@Getter
@Setter
public class MethodInfo {
    public String className;
    public String methodName;
    public String signature;
    public String subSignature;
    public String returnType;
    public String modifiers;
    public int paramNum;
    public List<String> paramters = new ArrayList<>();
    public Boolean isStatic;
    public boolean concrete;
    public boolean constructor;
    public boolean mainMethod;
    public int sourceLine = -1;
    public int unitCount;
    public int branchCount;
    public int cyclomaticComplexity = 1;
    public String jimpleBody = "";

    public MethodInfo() {
    }

    public MethodInfo(String className,
                      String methodName,
                      String signature,
                      String subSignature,
                      String returnType,
                      List<String> parameterTypes,
                      String modifiers,
                      boolean staticMethod,
                      boolean concrete,
                      boolean constructor,
                      boolean mainMethod,
                      int sourceLine,
                      int unitCount,
                      int branchCount,
                      int cyclomaticComplexity,
                      String jimpleBody) {
        this.className = className;
        this.methodName = methodName;
        this.signature = signature;
        this.subSignature = subSignature;
        this.returnType = returnType;
        this.paramters = parameterTypes == null
                ? new ArrayList<>()
                : new ArrayList<>(parameterTypes);
        this.paramNum = this.paramters.size();
        this.modifiers = modifiers;
        this.isStatic = staticMethod;
        this.concrete = concrete;
        this.constructor = constructor;
        this.mainMethod = mainMethod;
        this.sourceLine = sourceLine;
        this.unitCount = unitCount;
        this.branchCount = branchCount;
        this.cyclomaticComplexity = cyclomaticComplexity;
        this.jimpleBody = jimpleBody == null ? "" : jimpleBody;
    }

    public List<String> getParameterTypes() {
        return Collections.unmodifiableList(paramters);
    }

    public String getDisplayLabel() {
        return methodName + "(" + String.join(", ", paramters) + ") : " + returnType;
    }
}
