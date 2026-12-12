package TestCaseDroid.analysis.evidence;

import TestCaseDroid.analysis.dataflow.DataFlowAnalyzer;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import javax.xml.XMLConstants;
import javax.xml.stream.*;
import java.io.*;
import java.util.*;
import java.util.jar.JarFile;
import java.util.stream.Collectors;

/** JaCoCo aggregates separate observations. It does not identify the caller, path, or argument. */
final class CoverageEvidence {
    private final Map<String, Object> report = new LinkedHashMap<>();
    private final String owner, pkg;
    private final int line;
    private String file;
    private MethodNode target;
    private int packages, classes, methods, files, lines;
    private int hit = -1, missed = -1, ci = -1, mi = -1;

    private CoverageEvidence(String signature, int line) {
        owner = DataFlowAnalyzer.extractClassFromSignature(signature).replace('.', '/');
        pkg = owner.contains("/") ? owner.substring(0, owner.lastIndexOf('/')) : "";
        this.line = line;
    }

    static Map<String, Object> check(JarFile jar, String signature, int line, byte[] xml) throws IOException {
        return new CoverageEvidence(signature, line).read(jar, signature, xml);
    }

    private Map<String, Object> read(JarFile jar, String signature, byte[] bytes) throws IOException {
        report.put("xmlSha256", ReviewEvidence.digest(bytes));
        report.put("buildIdentity", "UNVERIFIED");
        report.put("line", line);
        String path = owner + ".class";
        var entry = jar.getJarEntry(path);
        if (entry == null) return finish("CLASS_NOT_IN_JAR");
        if (jar.isMultiRelease() || jar.stream().filter(e -> path.equals(e.getName())).count() != 1)
            return finish("AMBIGUOUS_CLASS");
        ClassNode cls = new ClassNode();
        new ClassReader(ReviewEvidence.entry(jar, entry, 8 * 1024 * 1024))
                .accept(cls, ClassReader.SKIP_FRAMES);
        if (!owner.equals(cls.name)) return finish("CLASS_MISMATCH");
        file = cls.sourceFile;
        int owners = 0;
        for (MethodNode method : cls.methods) {
            boolean hasLine = false;
            for (var node : method.instructions) {
                if (node instanceof LineNumberNode && ((LineNumberNode) node).line == line) hasLine = true;
            }
            if (hasLine) owners++;
            String params = Arrays.stream(Type.getArgumentTypes(method.desc)).map(Type::getClassName)
                    .collect(Collectors.joining(","));
            String soot = "<" + owner.replace('/', '.') + ": " + Type.getReturnType(method.desc).getClassName()
                    + " " + method.name + "(" + params + ")>";
            if (soot.equals(signature)) {
                target = method;
                if (!hasLine) return finish("LINE_NOT_IN_METHOD");
            }
        }
        if (target == null || file == null) return finish("NO_DEBUG_MAPPING");
        if (owners != 1) return finish("SHARED_LINE");
        report.put("sourceFile", file);
        report.put("descriptor", target.desc);
        parse(bytes);
        if (packages > 1 || classes > 1 || methods > 1 || files > 1 || lines > 1) return finish("AMBIGUOUS_REPORT");
        if (classes == 0 || methods == 0 || hit < 0 || missed < 0 || (hit == 0 && missed == 0)) return finish("METHOD_NOT_REPORTED");
        report.put("methodCovered", hit > 0);
        if (files == 0 || lines == 0 || ci < 0 || mi < 0 || ci == 0 && mi == 0) return finish("LINE_NOT_REPORTED");
        report.put("coveredInstructions", ci);
        report.put("missedInstructions", mi);
        if (hit == 0 && ci > 0) return finish("INCONSISTENT_REPORT");
        return finish(ci > 0 ? "LINE_OBSERVED" : "LINE_NOT_OBSERVED");
    }

    private Map<String, Object> finish(String status) {
        report.put("status", status);
        return report;
    }

    private void parse(byte[] bytes) throws IOException {
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setXMLResolver((publicID, systemID, base, ns) -> {
            throw new XMLStreamException("External references disabled");
        });
        try {
            var reader = factory.createXMLStreamReader(new ByteArrayInputStream(bytes));
            try { parseElements(reader); }
            finally { reader.close(); }
        } catch (XMLStreamException | NumberFormatException e) {
            throw new IOException("Invalid JaCoCo XML", e);
        }
    }

    private void parseElements(XMLStreamReader xml) throws XMLStreamException {
        boolean inPackage = false, inClass = false, inMethod = false, inFile = false;
        Deque<String> elements = new ArrayDeque<>();
        while (xml.hasNext()) {
            int event = xml.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                switch (elements.pop()) {
                    case "package": inPackage = false; break;
                    case "class": inClass = false; break;
                    case "method": inMethod = false; break;
                    case "sourcefile": inFile = false; break;
                }
            }
            if (event != XMLStreamConstants.START_ELEMENT) continue;
            String tag = xml.getLocalName();
            String parent = elements.peek();
            if (elements.size() >= 64 || parent == null && !"report".equals(tag))
                throw new XMLStreamException("Expected JaCoCo report");
            elements.push(tag);
            String name = xml.getAttributeValue(null, "name");
            switch (tag) {
                case "package":
                    inPackage = ("report".equals(parent) || "group".equals(parent)) && pkg.equals(name);
                    if (inPackage) packages++;
                    break;
                case "class":
                    inClass = inPackage && "package".equals(parent) && owner.equals(name);
                    if (inClass) {
                        classes++;
                        if (!file.equals(xml.getAttributeValue(null, "sourcefilename"))) inClass = false;
                    }
                    break;
                case "method":
                    inMethod = inClass && "class".equals(parent) && target.name.equals(name)
                            && target.desc.equals(xml.getAttributeValue(null, "desc"));
                    if (inMethod) methods++;
                    break;
                case "counter":
                    if (inMethod && "method".equals(parent) && "INSTRUCTION".equals(xml.getAttributeValue(null, "type"))) {
                        if (hit >= 0) { methods++; break; }
                        hit = count(xml, "covered");
                        missed = count(xml, "missed");
                    }
                    break;
                case "sourcefile":
                    inFile = inPackage && "package".equals(parent) && file.equals(name);
                    if (inFile) files++;
                    break;
                case "line":
                    if (inFile && "sourcefile".equals(parent) && line == count(xml, "nr")) {
                        lines++;
                        ci = count(xml, "ci");
                        mi = count(xml, "mi");
                    }
                    break;
            }
        }
    }

    private static int count(XMLStreamReader xml, String attribute) throws XMLStreamException {
        String value = xml.getAttributeValue(null, attribute);
        if (value == null) return -1;
        int n = Integer.parseInt(value);
        if (n < 0) throw new XMLStreamException("Negative counter");
        return n;
    }
}
