# EcoSense 环境物理感知

<img src="app/src/main/res/drawable-nodpi/eco_launcher_art.png" width="96" height="96" alt="EcoSense 应用图标">

EcoSense 是面向《物理性污染控制》课程实践的 Android 应用。可以按地点离线采集、整理和分析五类污染因子，并通过互动动画观察物理现象。

## 下载和安装

打开 [v0.5.2 发布页](https://github.com/ewpao/EcoSense/releases/tag/v0.5.2)，在 **Assets** 中下载 `EcoSense-v0.5.2.apk`，再在手机上打开安装。历史版本见 [GitHub Releases](https://github.com/ewpao/EcoSense/releases)。

| 安装项目 | 要求 |
| --- | --- |
| Android 版本 | 64 位 Android 8.0（API 26）或更高，支持 `arm64-v8a` 和 `x86_64` |
| 应用包名 | `com.ecosense.app` |
| 安装包 | 沿用公开版本签名的 APK，版本号 `0.5.2`，构建号 `26` |
| 覆盖安装 | 已安装相同签名的旧内测包时可以直接升级，旧记录会自动迁移 |

安装包内含约 192 MB 的模型文件，首次加载还需要约 192 MB 的可用存储空间。

## 从采集到分析

1. **添加地点。** 点左上角菜单添加或切换地点。每个地点可保存多条记录。展开地点后可以查看、改名或删除单条记录。
2. **选择因子。** 在顶部切换污染因子。测噪声时，可以直接在监测页首张卡片设置声环境功能区。
3. **采集或录入。** 点「开始采集」，或用「录入」添加外部仪器读数和 Excel 数据。在监测页右上角「⋯ → 采样设置」选连续采集、预设定时或自定义 1 秒至 24 小时。连续采集时屏幕保持点亮，手动停止或退到后台时会保存已采到的数据。首次安装默认连续，升级会保留已有时长设置。
4. **查看分析。** 在「分析」页按当前地点和因子查看记录的趋势与统计。比如在「图书馆」分别保存早间、晚间两条噪声记录，再查看各自的均值、极值和等效声级。
5. **导出记录。** 在监测页右上角点「⋯ → 导出与分享」，勾选同地点的一条或多条记录。可保存 Excel、CSV 或 JSON，也可打开 Android 系统分享。Excel 含「记录汇总」和「样本明细」。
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

从「监测」页顶部选「噪声」，在原理演示下方展开「噪声治理实验」。选治理前记录时可按日期筛选。合适的 LAeq 记录会带入基线读数和统计。同一接收点可直接设置屏障插入损失，移动测点时需填写原测距和目标测距。没有实测记录时可从教学预设开始。

工作台默认展开当前步骤，前面的步骤用一行摘要显示。点「保存方案」固定模型预测，再从卡片开始复测或关联已有记录。复测结果并排显示预测降幅、实测降幅和预测差，图表与测量提示可按需展开。已保存方案可以重开，也可在「分析 → 实验结果」查看和导出。

例如 85 dB 在 1 m，接收距离 10 m 时为 65 dB。启用 10 dB 插入损失后为 55 dB。模型假设为理想自由声场点声源与指定的屏障插入损失。

实验保存到当前地点。展开侧栏的地点卡片，可在卡片内切换「监测记录」和「实验结果」。卡片右侧的加号新增当前类别，批量删除可在弹窗里切换类别。声环境功能区在监测页选择。旧版实验和已删除地点的实验可在「未归属地点」查看。

## 二期 · 监测与分析

| 入口 | 操作 |
| --- | --- |
| 监测 → 环境振动 | 采集后可切换 X/Y/Z 轴波形与频谱。频率以实际采样时间计算，结束时的有效窗口主频可在分析页查看。窗口不足、时间戳断档或高抖动时显示原因。 |
| 侧栏 → 编辑地点 / 监测 → 录入 | 设置 E1–E4 光环境分区，录入可区分水平照度与居室窗外垂直面照度。热环境支持气温和专业仪器 WBGT，可记录劳动强度、接触时间率、仪器与测点条件。 |
| 监测 → 原理演示下方的实验卡 | 噪声按基线、模拟、复测推进，在选记录时按日期筛选并查看统计。其他因子的实验卡提供「历史记录与治理前后对比」，按当前地点、因子和日期查记录。 |
| 实验卡 → 治理前后对比 | 选择同因子、同指标、同单位的两条记录。曲线共享纵轴，差值按治理后减治理前计算。记录统计显示有效样本的标准差，具备时长权重时显示时长加权算术均值。噪声 Leq 单独显示。 |

## 三期 · 四类治理实验

在「监测」切换因子，展开原理演示下方的治理实验，使用教学预设后即可调整参数。前后指标实时更新，曲线、示意和适用条件可按需展开。

| 实验 | 调整参数与观察结果 |
| --- | --- |
| 光污染 · 灯具遮光 | 调整灯高、光强、方向、光束角、测点和遮光条件。对比目标点和非目标点的照度，并用地面剖面观察光照分布。 [RPI 照明基础](https://www.lrc.rpi.edu/resources/publications/pdf/illuminationfund.pdf#page=23) |
| 环境振动 · 弹性支承隔振 | 调整质量、刚度、阻尼和激励频率。查看固有频率、阻尼比和力传递率。可将激励设为固有频率，观察零阻尼时的共振状态。 [MIT 隔振课程](https://ocw.mit.edu/courses/2-003sc-engineering-dynamics-fall-2011/resources/lecture-21-vibration-isolation/) |
| 热环境 · 平板隔热 | 调整导热系数、面积、温差和两组厚度。默认厚度从 2 cm 加到 4 cm，稳态导热速率从 80 W 降到 40 W。 [美国能源部导热手册](https://www.energy.gov/sites/default/files/2026-04/DOE-HDBK-1012-92_VOL2.pdf#page=28) |
| 电磁辐射 · 射频屏蔽 | 调整发射功率、方向增益、距离和屏蔽效能。远场假设下，同一测点增加 10 dB 屏蔽效能，功率密度降为原来的十分之一。 [FCC 远场功率密度公式](https://docs.fcc.gov/public/attachments/FCC-13-112A1.pdf#page=5) |

保存方案后，可从侧栏按地点管理，也可从「已保存方案」重开。「分析 → 实验结果」展示保存时的参数和指标，可导出包含对应曲线的 PDF。问询输入框的加号可关联这些实验。工作台中的历史对比使用监测记录，模型结果标为教学模拟。

## 治理资料与课程报告

在监测页展开实验卡，点顶部的「治理资料」，可按当前因子和场景关键词查阅本地五段式建议。内容依次覆盖污染源控制、传播途径控制、接收端防护、适用条件和效果评价方法。点「用端侧 AI 解释」会将该条目的问题带到问询页，按发送后由手机生成补充解释。

在「分析 → 实验结果」选中方案，点右上角导出按钮，可勾选同地点、同因子的监测记录作为报告背景。以噪声实验为例，治理前为 66 dB(A)，设置 8 dB 的屏障插入损失，模型预测为 58 dB(A)。若复测为 60 dB(A)，报告会分别显示预测降幅 8 dB 和实测降幅 6 dB，以及测量来源。

| 格式 | 导出内容 |
| --- | --- |
| Excel `.xlsx` | 监测记录汇总与样本明细，可重新导入 |
| CSV `.csv` | 对齐 Excel 样本明细的列，UTF-8 编码带 BOM，适合表格和数据处理工具 |
| JSON `.json` | `schemaVersion` 为 `1`。监测记录包含样本、单位和本机评价状态，实验另含参数、前后指标和已选背景记录 |
| PDF `.pdf` | 单条监测分析或实验报告，含曲线、单位、模型适用条件和已选背景记录 |

导出可以保存到 Android 文件选择器，也可通过系统分享发送给所选应用。分享通过临时只读授权提供文件。 [Android 文件分享文档](https://developer.android.com/training/secure-file-sharing/share-file)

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

打开底栏「问询」，从输入框提问。问询支持中文流式回复、停止和重试。右上角「对话管理」可新建、打开、重命名和删除对话，历史保存在手机上。使用端侧问询时，可以在「系统设置 → AI 连接」测试内置模型。

点输入框左侧加号，在「监测记录」或「实验结果」里选择 1–3 项。端侧问询按下发送即可开始解读。问询使用 `R1` 引用记录、`E1` 引用实验。通过外部 API 解读监测记录时，发送前会预览化名摘要。切换关联范围会开启新的对话上下文，同一范围最多带入最近四轮。多条监测记录比较要求相同的因子、指标和单位。

右上角「资料库」可按污染因子阅读 11 份标准与技术资料摘要、8 份计算模板和 5 份教学实验方案。实验方案包含器材、布点、操作、数据处理和适用条件，可离线阅读或在问询中调出。常见计算题可直接写上数值及单位。 [标准资料](app/src/main/assets/advisor_references.json) · [计算模板](app/src/main/assets/advisor_calculations.json) · [教学实验方案](app/src/main/assets/advisor_experiments.json)

离线问询可以直接查内置标准限值、换算单位和对比已选记录。计算会展示公式和代入过程，缺少条件时可以下一条补上。比如发送「60 和 70 dB(A) 各持续 10 秒」，再问「第二段改成 20 秒」，可沿用同一题的数据重算。记录和实验分别引用 `R1`、`E1` 等编号。实验解读卡会显示基线、预测和变化量，点「参数与适用条件」可查看详情。

内置权重为 `MNN-Pocket-0.3B-Instruct-Q4_1.gguf`，使用 llama.cpp b12800 的 Android CPU 推理组件。模型和运行库的许可证已随安装包附带。 [模型文件与许可证](https://huggingface.co/taobao-mnn/MNN-Pocket-0.3B-GGUF) · [llama.cpp b12800](https://github.com/ggml-org/llama.cpp/releases/tag/b12800)

## 自带 API Key

在「系统设置 → AI 连接」选择「自带 API Key」进入首次配置，已有账号可点该选项旁的「配置」。填写供应商的 **HTTPS Base URL**、模型 ID 和 API Key，再点「保存并启用」。支持返回 SSE 的 OpenAI 兼容 Chat Completions。Base URL 可填供应商给出的 API 根地址，也可填完整的 `/chat/completions` 地址。使用百炼时，从业务空间复制对应地域的端点和已开通的模型 ID。 [百炼兼容 Chat API](https://help.aliyun.com/en/model-studio/qwen-api-via-openai-chat-completions)

首次打开配置会预填 DeepSeek 官方地址 `https://api.deepseek.com` 和模型 `deepseek-flash`，填入自己的 Key 即可启用。在已填写其他服务时，可点「填入 DeepSeek 默认值」回到预设。官方 DeepSeek 接口使用非思考模式回复。 [DeepSeek 接入文档](https://api-docs.deepseek.com/en/) · [DeepSeek Chat Completions](https://api-docs.deepseek.com/api/create-chat-completion/)

默认使用端侧问询。API 问询由手机直连所配置的服务，只有主动发问或点「测试 API」时发起调用。测试会发送一条简短消息，费用与限额按供应商账号计算。API Key 使用 Android Keystore 支持的加密存储，可在同一入口切回端侧或清除。 [Android Keystore](https://developer.android.com/privacy-and-security/keystore)

切换模式或更换配置会开启独立对话。API 问询仅带入同一对话的最近四轮。关联监测记录时，确认页会显示接收地址、化名摘要与本轮发送内容。实验解读、分析页 AI 报告和 AI Excel 导入使用端侧模型。

端侧和 API 问询的单轮回答上限为 1,024 token。启用 DeepSeek 官方 `deepseek-flash` 连接后，可从问询输入框左侧的「＋」开启「网页搜索」，例如询问「请搜索生态环境部发布的 GB 3096 原文」。DeepSeek 按问题决定是否执行搜索，引用的网页会显示在回复下方，点标题可打开原文。开关初始关闭，新建或切换对话后可重新开启。关联记录时，搜索请求仍需在化名摘要预览中确认。 [DeepSeek 网页搜索文档](https://api-docs.deepseek.com/guides/web_tools/#chat-completions-api)

## 分析报告与 PDF

打开底栏「分析」并选中一条记录。点「用 AI 解读」，报告会直接显示在趋势图下方，完成后随记录保存在手机。右上角导出入口可保存或分享 PDF 和 JSON。PDF 包含当前记录的地点、指标、统计值、趋势和本机评价。已生成的 AI 解读和参考资料也会随 PDF 导出。

在「实验结果」中选中一次实验后，右上角改为导出该实验的 PDF。报告列出地点、治理前后数值、模型、已保存参数、对比曲线和模拟评价。

PDF 采用 A4 版式并嵌入中文字体，可跨页显示长报告。报告和 Excel 映射在手机上推理，评价结论由本机规则计算。 [PDFBox Android](https://github.com/TomRoush/PdfBox-Android) · [Noto Sans SC 字体许可](app/src/main/assets/fonts/NotoSansSC-OFL.txt)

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

准备脚本将模型和固定版本的 llama.cpp 源码放到 `.local/offline-ai`，Gradle 打包时会复核模型的 SHA‑256。可运行 `gradlew.bat :app:testDebugUnitTest :app:lintDebug` 检查 Android 本地测试和静态分析。

Linux 云端使用同一套 JDK、SDK、NDK 和 CMake 版本，构建命令为：

```bash
bash tools/prepare-offline-ai.sh
bash gradlew --no-daemon assembleDebug lintDebug testDebugUnitTest --continue
```

GitHub Actions 的 **Android debug build** 使用 Ubuntu 执行这些检查。成功后可在该次运行的 Artifacts 下载 `EcoSense-debug`；Debug APK 用于测试，不是正式发布包。手机传感器和端侧推理仍应在 Android 真机上验收。

## 许可证

EcoSense 自有源码和文档采用 [MIT 许可证](LICENSE)。随应用分发的模型、推理库和字体按各自的许可证分发，许可文本随安装包附带。
