import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import com.alibaba.fastjson.JSON;
import java.util.stream.*;
import java.security.MessageDigest;
import javax.tools.ToolProvider;

import TestCaseDroid.analysis.reachability.*;
import TestCaseDroid.config.SootConfig;
import soot.Scene;
import soot.SootMethod;

/** Reproduce the fixed Juliet subset. Compile without processors; never run a test case. */
public class JulietBenchmark {
    static final String SHA = "d985f4177c2bcd7b03455a05c1c8f2e755f55c9eb250accd052f05f877347e60";
    static final String N = "CWE476_NULL_Pointer_Dereference";
    static final String D = "CWE369_Divide_by_Zero";
    static final List<String> TYPES = List.of("String","Integer","StringBuilder","int_array",
            "int_zero_divide","int_zero_modulo");
    static final List<Integer> FLOWS = List.of(41,51,52,53,54,66,67,71,72,73,74,81);
    static final List<String> ROLES = List.of("bad","goodG2B","goodB2G","control");

    static byte[] read(ZipFile z, String path) throws IOException {
        ZipEntry e = Objects.requireNonNull(z.getEntry(path), path);
        try (InputStream in = z.getInputStream(e)) { return in.readAllBytes(); }
    }

    static List<Integer> flows(String type) {
        // The upstream suite has no int_array_66 (array of arrays).
        return type.equals("int_array") ?
                FLOWS.stream().filter(f -> f != 66).collect(Collectors.toList()) : FLOWS;
    }

    static String folder(String type) {
        return type.startsWith("int_zero") ? D + "/s04/" + D : N + "/" + N;
    }

    static String stem(String type, int flow) {
        return folder(type) + "__" + type + "_" + flow;
    }

    static Path prepare(Path archive, Path dir) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var in = new java.security.DigestInputStream(Files.newInputStream(archive), digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        String hash = String.format("%064x", new java.math.BigInteger(1,digest.digest()));
        if (!SHA.equals(hash)) throw new IOException("Archive hash mismatch: " + hash);
        Path classes = Files.createDirectory(dir.resolve("classes"));
        Path servlet = dir.resolve("servlet-api.jar");
        List<String> compile = new ArrayList<>(List.of("-g","-proc:none","--release","11","-encoding","UTF-8",
                "-cp", servlet.toString(), "-d", classes.toString()));
        try (ZipFile z = new ZipFile(archive.toFile())) {
            Files.write(servlet, read(z, "Java/lib/servlet-api.jar"), StandardOpenOption.CREATE_NEW);
            List<String> names = new ArrayList<>();
            for (String type : TYPES) for (int flow : flows(type)) {
                String base = "testcases/" + stem(type, flow);
                if (flow == 41) names.add(base);
                else if (flow == 81) {
                    for (String suffix : List.of("a","_base","_bad","_goodG2B","_goodB2G")) names.add(base+suffix);
                } else {
                    int size = flow <= 54 ? flow - 49 : 2;
                    for (int n=0; n<size; n++) names.add(base + (char)('a'+n));
                }
            }
            for (String support : List.of("AbstractTestCase","AbstractTestCaseBase","IO"))
                names.add("testcasesupport/" + support);
            for (String name : names) {
                Path file = dir.resolve("src/" + name + ".java");
                Files.createDirectories(file.getParent());
                Files.write(file, read(z,"Java/src/" + name + ".java"), StandardOpenOption.CREATE_NEW);
                compile.add(file.toString());
            }
            System.out.println("Verified SHA-256, selected " + names.size() + " Java files");
        }
        if (ToolProvider.getSystemJavaCompiler().run(null, null, null, compile.toArray(String[]::new)) != 0)
            throw new IOException("Compilation failed");
        return classes;
    }

    // Read the pre-labelled operation line, not the nearest call to a helper or a log message.
    static int line(Path dir,String target,String method,String type) throws IOException {
        String marker = type.equals("int_zero_divide") ? "(100 / data)" :
                type.equals("int_zero_modulo") ? "(100 % data)" :
                type.equals("Integer") ? "data.toString()" : "data.length";
        List<String> code = Files.readAllLines(dir.resolve("src/"+target.replace('.','/')+".java"));
        boolean active = false;
        for (int i=0;i<code.size();i++) {
            String s = code.get(i);
            if (s.contains("void ")) active = s.contains("void " + method + "(");
            if (active && s.contains("IO.writeLine(") && s.contains(marker)) return i+1;
        }
        throw new IllegalArgumentException(target+"#"+method);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1 || ToolProvider.getSystemJavaCompiler() == null)
            throw new IllegalArgumentException("Run with a JDK and the path to the Juliet 1.3 Java ZIP");
        Path dir = Files.createTempDirectory(Path.of("target"),"juliet-");
        Path classes = prepare(Path.of(args[0]),dir);
        System.out.println("Selected classes: " + classes);
        List<String> roots = new ArrayList<>();
        for (String type : TYPES) for (int flow : flows(type)) for (String role : ROLES)
            roots.add("<testcases." + stem(type,flow).replace('/','.') + (flow==41?"":"a") +
                    ": void " + (role.equals("control")?"good":role) + "()>");
        new SootConfig().setupWorkspaceSoot(classes.toString(),true,roots);
        List<String> rows = new ArrayList<>();
        rows.add("type,flow,role,source,target,line,expectedMethod,expectedCondition,observedMethod,condition,siteStatus,reason");
        List<String> proofs = new ArrayList<>();
        int tp=0, fp=0, tn=0, fn=0, skippedPos=0, skippedNeg=0, methodErrors=0;
        for (String type : TYPES) for (int flow : flows(type)) for (String role : ROLES) {
            String base = "testcases."+stem(type,flow).replace('/','.');
            boolean control = role.equals("control");
            String suffix = control ? "bad" : role;
            String src = "<"+base+(flow==41?"":"a")+": void "+(control?"good":role)+"()>";
            String dst = base + (flow==41?"":flow==81?"_"+suffix:flow<=54?String.valueOf((char)('a'+flow-50)):"b");
            String sink = flow==81 ? "action" : suffix + "Sink";
            int ln = line(dir,dst,sink,type);
            SootMethod method = Scene.v().getSootClass(dst).getMethodByName(sink);
            String tgt = method.getSignature();
            String condition = type.startsWith("int_zero") ? "ZERO" : "NULL";
            var r = UnifiedReachabilityAnalyzer.analyzeLoadedCg(src,tgt,"CHA",12,100,
                    false,false,false,new KnownSite(ln,condition));
            String status = KnownSite.summarize(r);
            if (r.isReachable() == control || !r.getLimits().isEmpty()) methodErrors++;
            boolean positive = role.equals("bad");
            if ("INCONCLUSIVE".equals(status)) { if (positive) skippedPos++; else skippedNeg++; }
            else if ("MATCH".equals(status)) { if (positive) tp++; else fp++; }
            else if (positive) fn++;
            else tn++;
            String reason = r.getPaths().stream().map(w -> w.getSiteCheck().getReason())
                    .distinct().collect(Collectors.joining("|"));
            rows.add(String.join(",",type,""+flow,role,src,tgt,""+ln,""+!control,""+positive,
                    ""+r.isReachable(),condition,status,reason));
            proofs.add(JSON.toJSONString(JSON.parseObject(ReachabilityReport.json(r))));
        }
        if (rows.size() != 285) throw new AssertionError("Unexpected query count");
        Files.write(dir.resolve("results.csv"),rows);
        Files.write(dir.resolve("evidence.jsonl"),proofs);
        System.out.printf("Method errors: %d; TP=%d FP=%d TN=%d FN=%d unresolved positive=%d negative=%d%n",
                methodErrors,tp,fp,tn,fn,skippedPos,skippedNeg);
        System.out.println("Saved " + (rows.size()-1) + " queries to " + dir);
    }
}
