import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer;
import TestCaseDroid.config.SootConfig;
import com.alibaba.fastjson2.*;
import soot.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;
import javax.tools.ToolProvider;

/** Fixed JCG documents only. Compiles never executes. One Soot scene per example, no package rewriting. */
public final class JcgBenchmark {
    static final Path HOME_DIR = Path.of("benchmarks/jcg");
    static final Pattern CASE = Pattern.compile("(?m)^## ([A-Za-z0-9]+)\\s*\\n\\[//]: # \\(MAIN: ([\\w.]+)\\)");
    static final Pattern BLOCK = Pattern.compile("(?ms)^\u0060\u0060\u0060java[ \\t]*\\n// ([\\w/]+\\.java)\\n(.*?)^\u0060\u0060\u0060[ \\t]*$");
    static final Pattern TAG = Pattern.compile("(?s)@(?:Direct|Indirect)Call\\(([^)]*)\\)");
    static final Pattern ANNOTATION = Pattern.compile("(?s)@(?:Direct|Indirect)Calls?\\((?:[^()]|\\([^()]*\\))*\\)");
    static String group(String regex, String body) {
        var matcher = Pattern.compile(regex).matcher(body);
        if (!matcher.find()) throw new IllegalArgumentException("Unsupported annotation " + regex);
        return matcher.group(1);
    }
    static String digest(byte[] bytes) throws Exception {
        return String.format("%064x",new java.math.BigInteger(1,MessageDigest.getInstance("SHA-256").digest(bytes)));
    }
    static final class Entry {
        final String family, id, root, body;
        final Set<String> targets = new LinkedHashSet<>();
        Entry(String family,String id,String root,String body) {
            this.family=family; this.id=id; this.root=root; this.body=body;
            var tags = TAG.matcher(body);
            while (tags.find()) {
                String fields = tags.group(1);
                String name = group("name\\s*=\\s*\"([^\"]+)\"",fields);
                for (String column : List.of("resolvedTargets","prohibitedTargets")) {
                    if (!fields.contains(column)) continue;
                    var owners = Pattern.compile("\"L([\\w/$]+);\"").matcher(
                            group(column+"\\s*=\\s*(\\{[^}]*\\}|\"[^\"]+\")",fields));
                    while (owners.find()) targets.add((column.equals("resolvedTargets")?"YES":"NO")
                            +","+owners.group(1).replace('/','.')+","+name);
                }
            }
            if (targets.isEmpty()) throw new IllegalArgumentException("No annotation: "+id);
        }
        Path compile(Path directory) throws IOException {
            Path out = Files.createDirectories(directory.resolve(id).resolve("classes"));
            var args = new ArrayList<>(List.of("--release","8","-g","-proc:none","-encoding","UTF-8",
                    "-classpath",out.toString(),"-d",out.toString()));
            var blocks = BLOCK.matcher(body);
            while (blocks.find()) {
                Path java = directory.resolve(id).resolve(blocks.group(1));
                Files.createDirectories(java.getParent());
                String code=blocks.group(2).replaceAll("(?m)^import lib\\.annotations\\.callgraph\\.[^;]+;","");
                code=ANNOTATION.matcher(code).replaceAll(r -> r.group().replaceAll("[^\\n]"," "));
                args.add(Files.writeString(java,code,StandardOpenOption.CREATE_NEW).toString());
            }
            if (ToolProvider.getSystemJavaCompiler().run(null,null,null,args.toArray(new String[0]))!=0)
                throw new IOException("Compile failed: "+id);
            return out;
        }
        void evaluate(Path dir, PrintWriter log) {
            String start="<"+root+": void main(java.lang.String[])>";
            String failure=null;
            try {
                var out=compile(dir);
                new SootConfig().setupWorkspaceSoot(out.toString(),true,List.of(start));
                Scene.v().getMethod(start);
            } catch(Exception e) {
                System.err.println(id+": "+e);
                failure="SETUP_ERROR";
            }
            for(String label:targets) {
                var fields=label.split(",");
                String status=failure;
                SootMethod dst=null;
                if(status==null) {
                    var type=Scene.v().getSootClassUnsafe(fields[1],false);
                    if(type==null || !type.isApplicationClass()) status="EXTERNAL";
                    else {
                        var methods=new ArrayList<SootMethod>();
                        for(var method:type.getMethods())
                            if(method.getName().equals(fields[2])) methods.add(method);
                        if(methods.size()!=1) status="AMBIGUOUS";
                        else dst=methods.get(0);
                    }
                }
                var row=JSONObject.of("family",family,"case",id,"source",start,
                        "target", dst==null ? fields[1]+"#"+fields[2] : dst.getSignature(),"expected",fields[0]);
                for(boolean include:new boolean[]{false,true}) {
                    String key=include?"expanded":"default";
                    if(status!=null) { row.put(key,status); continue; }
                    try {
                        var r=UnifiedReachabilityAnalyzer.analyzeLoadedCg(start,dst.getSignature(),"CHA",12,50,
                                false,include,false,null);
                        row.put(key,r.getStatus());
                        row.put(key+"Boundaries",r.getBoundaries());
                        row.put(key+"Limits",r.getLimits());
                        if(r.isReachable()) row.put(key+"Witness",r.getPaths().get(0).getMethodSignatures());
                    } catch(Exception e) {
                        System.err.println(id+": "+e);
                        row.put(key,"QUERY_ERROR");
                    }
                }
                log.println(row.toJSONString());
            }
            log.flush();
            if(log.checkError()) throw new IllegalStateException("Could not persist results");
            System.out.println(id+" "+targets.size());
        }
    }

    public static void main(String[] args) throws Exception {
        if(args.length!=1) throw new IllegalArgumentException("Specify local JCG document directory");
        var entries=new LinkedHashMap<String,Entry>();
        for(String line:Files.readAllLines(HOME_DIR.resolve("SHA256SUMS"))) {
            String[] columns=line.split("  ");
            byte[] bytes=Files.readAllBytes(Path.of(args[0],columns[1]));
            if(!digest(bytes).equals(columns[0])) throw new IOException("JCG SHA-256 mismatch: "+columns[1]);
            String body=new String(bytes,StandardCharsets.UTF_8).replace("\r","");
            var m=CASE.matcher(body);
            while(m.find()) {
                int end=body.indexOf("\n## ",m.end());
                var e=new Entry(columns[1].replace(".md",""),m.group(1),m.group(2),body.substring(m.end(),end<0?body.length():end));
                if(entries.put(e.id,e)!=null) throw new IOException("Duplicate example");
            }
        }
        if(entries.size()!=61) throw new IOException("Expected 61 entries: "+entries.keySet());
        Path dir=Files.createTempDirectory(Path.of("target"),"jcg-run-");
        System.out.println("Results: "+dir);
        try(var log=new PrintWriter(Files.newBufferedWriter(dir.resolve("results.jsonl")))) {
            for(Entry e:entries.values()) e.evaluate(dir,log);
        }
    }
}
