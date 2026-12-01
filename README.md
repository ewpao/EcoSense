# EcoSense 环境物理感知

<img src="app/src/main/res/drawable-nodpi/eco_launcher_art.png" width="96" height="96" alt="EcoSense 应用图标">

EcoSense 是面向《物理性污染控制》课程实践的 Android 应用。可以按地点离线采集、整理和分析五类污染因子，并通过互动动画观察物理现象。

## 下载和安装

打开 [v0.4.0-alpha.2 发布页](https://github.com/ewpao/EcoSense/releases/tag/v0.4.0-alpha.2)，在 **Assets** 中下载 `EcoSense-v0.4.0-alpha.2.apk`，再在手机上打开安装。历史版本见 [GitHub Releases](https://github.com/ewpao/EcoSense/releases)。

| 安装项目 | 要求 |
| --- | --- |
| Android 版本 | 64 位 Android 8.0（API 26）或更高，支持 `arm64-v8a` 和 `x86_64` |
| 应用包名 | `com.ecosense.app` |
| 安装包 | 调试签名内测 APK，版本号 `0.4.0-alpha.2`，构建号 `15` |
| 覆盖安装 | 已安装相同签名的旧内测包时可以直接升级，旧记录会自动迁移 |

安装包内含约 192 MB 的模型文件，首次加载还需要约 192 MB 的可用存储空间。

## 从采集到分析

1. **添加地点。** 点左上角菜单添加或切换地点。每个地点可保存多条记录。展开地点后可以查看、改名或删除单条记录。
2. **选择因子。** 在顶部切换污染因子。测噪声时，可以直接在监测页首张卡片设置声环境功能区。
3. **采集或录入。** 点「开始采集」，或用「录入」添加外部仪器读数和 Excel 数据。在监测页右上角「⋯ → 采样设置」选连续采集、预设定时或自定义 1 秒至 24 小时。连续采集时屏幕保持点亮，手动停止或退到后台时会保存已采到的数据。首次安装默认连续，升级会保留已有时长设置。
4. **查看分析。** 在「分析」页按当前地点和因子查看记录的趋势与统计。比如在「图书馆」分别保存早间、晚间两条噪声记录，再查看各自的均值、极值和等效声级。
5. **导出记录。** 在监测页右上角点「⋯ → 导出 Excel」，勾选同地点的一条或多条记录，保存为 `.xlsx`。工作簿包含「记录汇总」和「样本明细」。
6. **批量删除。** 在侧边菜单「地点」同一排点清扫图标，可跨地点勾选记录。确认后会删除选中的记录及对应采样数据。

侧边菜单可切换外观。左下角「设置」可管理应用权限、测试端侧 AI 和查看开发者与版本。点「反馈邮箱」可复制 `ewpaoltf@gmail.com`。录入可以保存到「未归属地点」，移除地点时，其记录也会保留在该分组。

## 互动原理演示

在监测卡下方播放、暂停或拖动进度。画布以 16∶9 等比显示，窄屏上下排列，宽屏把控制放在画面右侧。旋转后保留播放状态、进度和当前参数。

| 污染因子 | 可调参数 | 观察内容 |
| --- | --- | --- |
| 噪声 | 声源幅度 | 波阵面扩散、远端衰减和测点波形 |
| 光污染 | 遮光程度 | 主光束收窄与窗面溢光变化 |
| 环境振动 | 振源幅度 | 设备运动经支承传入地面，远端波动逐渐衰减 |
| 热环境 | 热源强度 | 热羽流上升、两侧回流和相对热量变化 |
| 电磁辐射 | 场强幅度 | 电场和磁场同相振荡，振动方向相互垂直 |

## 噪声治理实验

从「监测」页顶部选「噪声」，在原理演示下方展开「噪声治理实验」。调节 1 m 参考声级和接收距离，开启屏障后可调插入损失。治理前后结果、距离曲线和声场示意同时更新。保存后可直接点「查看实验分析」，或在「分析 → 实验结果」选择任一次已保存实验，查看模型评价、曲线和参数。

例如 85 dB 在 1 m，接收距离 10 m 时为 65 dB。启用 10 dB 插入损失后为 55 dB。模型假设为理想自由声场点声源与指定的屏障插入损失。

实验保存到当前地点。侧栏在「监测记录」与「实验结果」之间切换，使用同样的新增、打开、改名、删除和批量删除入口。旧版实验和已删除地点的实验可在「未归属地点」查看。

## Excel 导入

先在侧边菜单选择地点，再在录入面板选择污染因子。点「导入 Excel」并选择有「数值」列的 `.xlsx` 文件。可选的「记录名称」可把同地点的不同批次分开。时间列可使用 Excel 日期单元格、ISO 日期时间或 Unix 毫秒时间戳。缺少时间列时按表格行序显示趋势。

| 记录名称 | 污染因子 | 指标 | 单位 | 时间 | 数值 |
| --- | --- | --- | --- | --- | --- |
| 图书馆早间 | 噪声 | LAeq | dB(A) | 2026-11-29T08:30:00+08:00 | 48.2 |
| 图书馆晚间 | 噪声 | LAeq | dB(A) | 2026-11-29T20:30:00+08:00 | 52.1 |

导出的工作簿也可重新导入，在当前地点生成独立记录。导入过程离线运行，校验失败时整批回退。导入上限为每个工作簿 60,000 行和解压后 32 MB 的表格数据。

如果表头是「采集时刻」「A 计权声级」等自定义写法，点「AI 分析导入」。端侧模型从程序筛出的候选中建议工作表、读数列、时间列和行范围。可手动调整映射，核对单位、样例和跳过的行数，再点「确认导入」。每次预览一张工作表。

## 设备能力与适用范围

| 因子 | 手机采集与录入 |
| --- | --- |
| 噪声 | 使用麦克风估测声级，支持 A 计权和校准偏移。可录入外部声级计读数。 |
| 光污染 | 有光照传感器的设备可读取照度。窗面照度等特定指标可录入仪器读数。 |
| 环境振动 | 可读取加速度传感器数据。振动级评价需使用对应指标和测量条件。 |
| 热环境 | 设备具备环境温度传感器时可采集。WBGT 等指标可录入仪器读数。 |
| 电磁辐射 | 通过手动录入或 Excel 使用外部仪器读数。 |

手机读数适用于课程实验与趋势观察。标准参考会检查仪器校准、测量指标、功能区和时段等条件，缺少必需条件时显示「暂无法评价」。内置规则见 [标准数据](app/src/main/assets/standards.json)。

## 离线与隐私

采集、记录分析、演示和 Excel 功能按离线流程运行。噪声采集时使用麦克风，原始音频在内存中处理，设备保存数值与统计记录。Excel 文件通过 Android 的系统文件选择器读取或保存。

## 端侧 AI 问询

打开底栏「问询」，从胶囊输入框提问，或点下方的快捷题。问询支持中文流式回复、停止和重试。右上角「对话管理」可新建、打开、重命名和删除对话，历史保存在手机上。在「系统设置 → 端侧 AI」可以测试内置模型是否可加载。

点输入框左侧加号，在「监测记录」或「实验结果」里选择 1–3 项。确认窗用 `R1` 表示记录、用 `E1` 表示实验，展示本轮摘要。切换关联范围会开启新的对话上下文，同一范围最多带入最近四轮。多条监测记录比较要求相同的因子、指标和单位。

右上角「资料库」可按污染因子阅读 11 份标准与技术资料摘要、8 份计算模板和 5 份教学实验方案。实验方案包含器材、布点、操作、数据处理和适用条件，可离线阅读或在问询中调出。常见计算题可直接写上数值及单位。 [标准资料](app/src/main/assets/advisor_references.json) · [计算模板](app/src/main/assets/advisor_calculations.json) · [教学实验方案](app/src/main/assets/advisor_experiments.json)

内置权重为 `MNN-Pocket-0.3B-Instruct-Q4_1.gguf`，使用 llama.cpp b12800 的 Android CPU 推理组件。模型和运行库的许可证已随安装包附带。 [模型文件与许可证](https://huggingface.co/taobao-mnn/MNN-Pocket-0.3B-GGUF) · [llama.cpp b12800](https://github.com/ggml-org/llama.cpp/releases/tag/b12800)

## 分析报告与 PDF

打开底栏「分析」并选中一条记录。点「用 AI 解读」，报告会直接显示在趋势图下方，完成后随记录保存在手机。右上角 PDF 图标打开 Android 文件保存界面。PDF 包含当前记录的地点、指标、统计值、趋势和本机评价。已生成的 AI 解读和参考资料也会随报告导出。

在「实验结果」中选中一次实验后，右上角改为导出该实验的 PDF。报告列出地点、治理前后数值、模型、已保存参数、对比曲线和模拟评价。

PDF 采用 A4 版式并嵌入中文字体，可跨页显示长报告。问询、报告和 Excel 映射均在手机上推理，评价结论由本机规则计算。 [PDFBox Android](https://github.com/TomRoush/PdfBox-Android) · [Noto Sans SC 字体许可](app/src/main/assets/fonts/NotoSansSC-OFL.txt)

## 技术栈与架构

- **平台**采用原生 Android 和 Kotlin。最低 API 26，编译与目标 API 35，JVM 17。
- **界面**采用 Jetpack Compose 和 Material 3。趋势图和原理动画由 Compose Canvas 绘制。
- **数据**采用 MVVM、Repository、Coroutines 和 Flow。Room 保存地点与记录，DataStore 保存设置。
- **构建**采用 Gradle Kotlin DSL、Version Catalog 和 KSP。

## 包结构

```
app/src/main/java/com/ecosense/app/
├── EcoSenseApplication.kt          # 手动依赖注入容器 (AppContainer)
├── MainActivity.kt                 # 应用入口
├── core/
│   ├── model/                      # 纯 Kotlin 领域模型（无 Android 依赖）
│   ├── physics/                    # 纯 Kotlin 物理与空间插值算法（无 Android 依赖）
│   ├── data/
│   │   ├── local/                  # Room 7 表实体、DAO、Database、Migration
│   │   ├── exchange/               # Excel 工作簿导入导出
│   │   ├── preferences/            # 应用设置
│   │   ├── seed/                   # standards.json / knowledge_base.json
│   │   └── repository/             # StandardsEvaluator / MonitoringRepository / ExperimentRepository
│   └── sensors/                    # 统一传感器抽象（M2+）
├── ui/                             # 主题、监测/分析导航与地点列表
└── feature/                        # 监测、分析与原理演示界面
```

## 构建与测试命令

使用 JDK 17、Android SDK 35、NDK `28.2.13676358` 和 CMake `3.22.1`。用 Android Studio 的 SDK Manager 安装工具链，再在仓库根目录准备模型与原生依赖并构建。构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

```powershell
.\tools\prepare-offline-ai.ps1
.\gradlew.bat assembleDebug lintDebug testDebugUnitTest --continue
```

准备脚本将模型和固定版本的 llama.cpp 源码放到 `.local/offline-ai`，Gradle 打包时会复核模型的 SHA‑256。Windows 下的 Robolectric 测试有一项既有的 `FileProvider` 路径用例失败，详见 [开发进度](PROGRESS.md)。

## 许可证

EcoSense 自有源码和文档采用 [MIT 许可证](LICENSE)。随应用分发的模型、推理库和字体按各自的许可证分发，许可文本随安装包附带。
