# TODO List

## Completed
- [x] 升级至 Soot `4.7.1` 与 Java 11 基线（支持现代高版本 JDK 字节码，集成 ASM 9.9+）
- [x] 打造基于 FlatLaf（浅色/深色双主题）的现代 Swing 一体化静态分析工作台（类树浏览、CG/CFG/ICFG 交互画布、缩略小地图、路径高亮、Jimple/数据流检查器）
- [x] 修复非静态/带参入口方法在 `Spark`/`VTA`/`RTA` 下的对象分配桩，提升多态虚调用分析精度
- [x] 增加对未知源方法漏洞路径（任意应用入口 -> 目标 Sink）的回溯分析与验证（`--reachability unknown`）
- [x] 新增方法内活跃变量（Live Variables）、到达定值（Reaching Definitions / Def-Use）与死存储检测（`--dataflow`）
- [x] 将 `ClassInfoExtractor` 重构为纯 Soot 静态提取（消除反射 `newInstance()` 安全隐患）
- [x] 修复 `BuildICFG` 赋值调用（`AssignStmt`）漏报与全局静态状态污染
- [x] 美化生成的图，支持 PNG 与 DOT 导出
- [x] 优化各种图的输入函数，支持完整 Soot 签名、IDEA `Class#method` 引用及工作区自动扫描（`--scan`）
- [x] 修改函数入口方式，更好适应 JAR 包调用

## Backlog
- [ ] Neo4j 图数据库持久化集成（可选扩展）
- [ ] 跨项目回归测试用例自动比对脚本扩展
