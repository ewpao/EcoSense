# EcoSense 开发进度（PROGRESS.md）

## 里程碑进度

| 任务 | 状态 | 说明 |
|---|---|---|
| M1-1 工具链检查与环境配置 | 已完成 | Temurin JDK `17.0.21.1`（`%LOCALAPPDATA%\Programs\Eclipse Adoptium\jdk-17`）、Android SDK（`cmdline-tools;latest`、`platform-tools`、`platforms;android-35`、`build-tools;35.0.0` at `%LOCALAPPDATA%\Android\Sdk`）、Gradle `8.10.2` Wrapper 已就绪。 |
| M1-2 Gradle 工程骨架与初始文档 | 已完成 | `settings.gradle.kts`、`build.gradle.kts`、`gradle.properties`、`gradle/libs.versions.toml`、`app/build.gradle.kts`（KSP `room.schemaLocation`）、`AndroidManifest.xml`（零 `INTERNET` 权限、`required="false"` 硬件特性、`FileProvider`）、`EcoSenseApplication.kt`、`MainActivity.kt`、`README.md`、`PLAN.md`、`PROGRESS.md`。 |
| M1-3 纯领域模型与 P0 物理层 | 已完成 | `core.model`（11 个领域类型）与 `core.physics`（`MathGuards`、`AcousticsEngine`、`StatisticsEngine`、`IdwInterpolator`、`NoiseControlModel`），零 `android.*`/`androidx.*` 导入；已完成 Iteration 2 加固（`IdwInterpolator` `(minD/d)^p` 权重防溢出/下溢、`StatisticsEngine.computeSummary` 零方差/错位时间戳返回 `null` 斜率）。 |
| M1-4 Room 7 表数据库与国标/种子数据 | 已完成 | `EcoSenseDatabase`（7 张表、`MIGRATION_1_2`、`exportSchema = true`）、6 个 DAO（含分页与 `Flow`）、`SettingsDataStore`（12+1 项设置）、`assets/standards.json`（94 条国标规则）、`assets/knowledge_base.json`（5 个物理域五段式知识条目）、`InitialSeedData`（以 `standardDao.count() == 0` 为首次事务播种基准，用户删除测点/监测记录后重启不复活）、`StandardsEvaluator`（严格 `"暂无法评价"` 护栏：新增负值电磁辐射、`SENSOR` WBGT 及噪声未知子指标拒评）。 |
| M1-5 M1 单元测试与持久化测试 | 已完成 | 6 套测试（Iteration 2 共 **31 个**测试用例全部通过，覆盖 AC-1/2/3/8/9、A 计权、统计、IDW 极端高次幂防溢出、同时间戳汇总、GB 3096—2008 / GBZ 2.2—2007 与全领域 `"暂无法评价"`、Robolectric 文件数据库写入/删除→关闭→重开持久化、DataStore 与仓储分页）。 |
| M2-1 构建与测试依赖接线 | 已完成 | `gradle/libs.versions.toml` 新增 `truth = "1.4.4"`；`app/build.gradle.kts` 将 `src/sharedTest/java` 接入 `test` 与 `androidTest` `sourceSets`，新增 Compose UI Test 与 Truth 测试依赖；`AndroidManifest.xml` 保持零 `INTERNET` 权限。 |
| M2-2 极简毛玻璃主题与三 Tab 壳层 | 已完成 | `com.ecosense.app.ui.theme`（`Color`、`Type`、`Theme`、`GlassModifiers` 三级低雾玻璃与 API 31+ 背景层 `RenderEffect`，零前景文字 `Modifier.blur()`）与 `com.ecosense.app.ui.shell`（`TopFloatingHeader`、`BottomFloatingNav`、`EcoSenseDrawer`、`StationPickerSheet`、`FloatingToast`、`EcoSenseShell`），严格还原纯白 `#FFFFFF` / 纯黑 `#000000` 及 Tab 3 条件输入框。 |
| M2-3 统一传感器抽象与噪声引擎接线 | 已完成 | `com.ecosense.app.core.sensors`（`SensorProvider`、`SensorProviderRegistry`、`NoiseSensorProvider`、`MockSensorProvider`、`ManualInputProvider`、`LightSensorProvider`、`VibrationSensorProvider`、`TemperatureSensorProvider`）；`NoiseSensorProvider` 内存环形缓冲零 PCM 落盘、可注入 `AudioCaptureFactory`、`UNPROCESSED -> VOICE_RECOGNITION -> MIC` 降级、IEC 61672-1 A 计权与削波/AGC 检测；`ELECTROMAGNETIC` 严格返回 `MissingHardware`；`TemperatureSensorProvider` 仅使用 `TYPE_AMBIENT_TEMPERATURE`。 |
| M2-4 监测首页、ViewModel 与壳层接入 | 已完成 | `EcoSenseApplication`（挂载 `SensorProviderRegistry` 与 `MonitorViewModelFactory`）、`EcoSenseDatabase.resetForTests()`、`SettingsDataStore`（4 项控制策略开关 + 校准采样原子写入）、`MonitorViewModel` / `MonitorUiState`、`MonitorScreen`、`NoiseChart`、`CalibrationSheet`、`ManualInputSheet`、`ControlShellScreen`、`AdvisorShellScreen` 与 `MainActivity`（UI 与 Activity 零物理计算、零 Room DAO、零 `AudioRecord`）。 |
| M2-5 M2 单元测试与 Robolectric UI 测试 | 已完成 | `sharedTest` 新增 `FakeAudioCaptureFactory`（含可阻塞 `onStopHook`）；Iteration 6 防连击穿透加固与连续 2 次 `--rerun-tasks` 验证后 `NoiseSensorProviderTest`（8 项）、`SensorProviderRegistryTest`（5 项）、`MonitorViewModelTest`（15 项）、`EcoSenseShellUiTest`（13 项）全部通过，M1 + M2 共 **72/72** 通过。 |
| M3–M6 后续里程碑 | 计划中 | 校园地图和 IDW 热力图界面暂停。噪声控制实验室、多传感器实验、治理助手、报告导出和端到端验收待推进。 |

## 2026-11-29 互动原理演示（0.2.2-p0）

- 重做噪声、光污染、振动、热环境和电磁场的绘制。五个场景均支持播放、暂停、拖动进度及实时调整对应参数，并提供浅色和深色配色。
- 旧横屏回归测得画布宽高比约为 6.26。新版用同一尺度映射横纵轴到 16∶9 画布，按可用宽度把控制排在画面下方或右侧。状态恢复测试覆盖播放、进度和当前参数。
- Android 离屏渲染验证了宽、窄视口的图形一致性。Debug APK 构建号为 `8`，签名与上一版一致。Lint 0 错误，回归 136/137 通过。唯一失败为既有 Windows Robolectric `FileProvider` 路径用例。本轮未连接真机。

## 2026-11-29 系统设置与批量删除（0.2.1-p0）

- 侧边菜单「设置」打开应用系统设置，提供外观切换、Android 应用权限入口及版本信息。
- 监测页右上角菜单提供采样设置与 Excel 导出。左上角侧栏按钮和右上角菜单按钮使用同款 44 dp 圆形毛玻璃组件。
- 侧边菜单支持跨地点勾选并批量删除记录。确认后在一次事务中删除所选会话及其采样数据。
- Debug APK 已构建，构建号为 `7`，签名与上一版一致。Lint 已通过。JVM 回归 132/133 通过，唯一失败为既有 Windows Robolectric `FileProvider` 路径用例。端到端用例覆盖菜单入口、按钮尺寸和跨地点批量删除。当前未连接 Android 设备。

## 2026-11-29 采集与分析（0.2.0-p0）

- 底部导航改为监测与分析。分析页按当前地点和污染因子查看各条记录的趋势与统计。侧边菜单按地点展开多条记录，支持新增、改名、查看和删除，底部增加设置与赞赏入口。
- 监测首张卡片可直接设置声环境功能区。设置支持连续采集、预设定时和自定义 1–86400 秒。结束采集时按会话保存汇总与分时样本。Room 迁移保留已有数据。
- 监测页右上角可选中同地点多条记录导出为 `.xlsx`，包含记录汇总和样本明细。录入面板可导入 `.xlsx` 到当前地点。
- Debug APK 已构建，升级签名与上一版一致。Lint 0 错误。JVM 回归 130/131 通过，覆盖连续采集、退页保存、旧版数据库迁移、Excel 往返和地点管理。唯一失败为既有 Windows Robolectric `FileProvider` 路径测试。独立读取库成功读取导出的两条记录。ADB 未发现设备，待真机复验。

## 2026-11-29 桌面图标（0.1.4-p0）

- 将用户提供的 1024 × 1024 PNG 接入 Android 自适应图标，字标留在遮罩安全区内。
- Debug APK 构建、签名及包内图标资源检查通过。Lint 无错误，真机桌面未复验。

## 2026-11-29 地点管理界面（0.1.3-p0）

- 侧边菜单的地点列表采用圆角玻璃卡，当前地点以勾选标记。添加、编辑和删除确认沿用同一套弹层与按钮，声环境功能区在表单内展开。
- APK 构建和签名检查通过。15 项 Compose 界面测试通过，覆盖功能区选择、添加、改名、切换和删除。Lint 无错误，真机视觉效果待复验。

## 2026-11-29 毛玻璃弹层与独立动画（0.1.2-p0）

- 顶部污染因子菜单沿用圆角毛玻璃弹层。手动录入、校准和侧边菜单采用高遮盖底色，边缘高光沿圆角绘制，背景页面单独虚化。
- 首页监测卡下方新增「原理演示」卡，随五种污染因子切换，可播放、暂停和拖动进度。演示独立于采集与记录，旧模拟记录留在数据库内，并从首页读数筛选中排除。
- 纯白和纯黑切换合并为侧边菜单右下角的太阳或月亮按钮。侧边菜单已移除国标参考卡。
- 已重新构建 Debug APK，版本 `0.1.2-p0`，`versionCode=3`。全量 JVM 回归通过 123 项，Windows Robolectric 的既有 `FileProvider` 测试仍失败。15 项界面测试全部通过。ADB 未检测到设备，真机视觉效果待复验。

## 2026-11-29 手机试用调整（0.1.1-p0）

- 顶部中间直接切换噪声、光照、振动、热环境及电磁辐射。首页底部因子卡片已移除。
- 侧边菜单统一添加、编辑、选择和删除自定义地点。声环境功能区选填。首次安装地点列表为空，升级后旧预设地点隐藏，旧记录保留。删除自定义地点时解除记录关联。
- 抽屉打开后模糊其背后的主界面，并提高抽屉底色遮盖。问询气泡、输入区和附加选项提高遮盖，输入区下方以渐变遮住滚动文字。抽屉主题选项显示为「外观」。
- 「演示模式」提供五种 Canvas 动画，涉及声波传播、人工照明、机械振动、热传递及电磁波。模拟读数带「模拟」来源标记。
- 已构建 `app/build/outputs/apk/debug/app-debug.apk`。包名 `com.ecosense.app`，`versionCode=2`，签名验证通过且与上一版使用同一证书。
- 全量 JVM 回归 122/123 通过，覆盖自定义地点增删改、记录保留、五因子切换及演示入口。唯一失败是接手前已复现的 Windows Robolectric `FileProvider` 测试。Lint 0 错误，25 警告。
- ADB 未发现已连接设备。本轮尚未执行真机安装、动画和毛玻璃视觉复验。

## 验证记录（2026-11-27 — Iteration 2）

- **执行命令**：`.\gradlew.bat testDebugUnitTest assembleDebug lintDebug --rerun-tasks --console=plain`（工作目录：`项目根目录`）
- **退出码**：`0`（`BUILD SUCCESSFUL in 1m 17s`，`57 actionable tasks: 57 executed`）
- **单元测试结果**（**31/31 通过**，0 失败，0 错误，0 跳过）：
  - `NoiseControlModelTest`：4/4 通过
  - `AcousticsEngineTest`：5/5 通过
  - `StatisticsEngineTest`：4/4 通过（新增同时间戳 `computeSummary` 返回 `trendSlopePerSec == null` 测试）
  - `IdwInterpolatorTest`：4/4 通过（新增 `d = 2e-9, power = 50.0` 防溢出测试）
  - `StandardsEvaluatorTest`：10/10 通过（新增负值电磁辐射、`SENSOR` `WBGT` 及不支持噪声 `metricSubType` 测试）
  - `EcoSenseDatabasePersistenceTest`（Robolectric SDK 34 文件数据库）：4/4 通过（新增全删测点与监测记录关闭重开不复活验证）
- **Debug APK 产物**：`app/build/outputs/apk/debug/app-debug.apk`（`19,577,357` 字节）
- **Room Schema 导出**：`app/schemas/com.ecosense.app.core.data.local.EcoSenseDatabase/1.json`（7 张表：`monitoring_points`、`monitoring_sessions`、`measurements`、`experiments`、`experiment_parameters`、`standards`、`knowledge_base`）
- **Lint 检查**：`0` errors，`76` warnings（`HighSamplingRate`、`AndroidGradlePluginVersion`、`GradleDependency`、M1 预留资源 `UnusedResources`、待 M2 补充的 `MissingApplicationIcon`）。
- **仪器测试说明**：当前环境未连接真机或 Android 模拟器，暂未执行 `connectedDebugAndroidTest`；Room 持久化已通过 Robolectric 文件型 SQLite（写入/删除→关闭→重建实例读取）完成验证。

## 验证记录（2026-11-28 — M2 Iteration 1）

- **执行命令（M1 + M2 定向全量回归 + 构建 + Lint）**：`.\gradlew.bat testDebugUnitTest --tests "com.ecosense.app.core.*" --tests "com.ecosense.app.feature.*" assembleDebug lintDebug --rerun-tasks --console=plain`（工作目录：`项目根目录`）
- **退出码**：`0`（`BUILD SUCCESSFUL in 2m 21s`，`57 actionable tasks: 57 executed`）
- **单元测试与 Robolectric UI 测试结果**（M1 31 项 + M2 20 项 = **51/51 通过**，0 失败，0 错误，0 跳过）：
  - M1 回归（31/31）：`NoiseControlModelTest`（4/4）、`AcousticsEngineTest`（5/5）、`StatisticsEngineTest`（4/4）、`IdwInterpolatorTest`（4/4）、`StandardsEvaluatorTest`（10/10）、`EcoSenseDatabasePersistenceTest`（4/4）
  - M2 新增（20/20）：
    - `NoiseSensorProviderTest`（5/5）：A 计权、增益校准偏移、削波检测、AGC 异常抑制、非阻塞读取与 `stop()` / `release()` 幂等释放（`saveRawAudio` 始终禁用，零 PCM 落盘）
    - `SensorProviderRegistryTest`（4/4）：`ELECTROMAGNETIC` 严格返回 `MissingHardware`（绝不使用磁力计）、`TEMPERATURE` 仅查 `TYPE_AMBIENT_TEMPERATURE`、`LIGHT` / `VIBRATION` 能力检查与模拟回退
    - `MonitorViewModelTest`（5/5）：种子测点与国标加载、未校准免责提醒保留、停止采集写入单条 `MonitoringSession` + 汇总 `Measurement`、`PermissionRequired` 回退、关闭 A 计权输出 `SPL_RAW` 暂无法评价、手工录入与校准参数持久化
    - `EcoSenseShellUiTest`（6/6，Robolectric Compose UI）：Tab 3 条件输入框显隐、纯白/纯黑主题切换、点位选择器与侧边抽屉切换、种子测点来源与未校准提示显示、缺硬件回退演示模式、人工录入弹窗校验与写入
- **全量未过滤测试说明**：全工程另含并行 `E2E_Testing_Track` 测试套件；执行无过滤 `testDebugUnitTest` 共运行 101 项测试（100/101 通过），唯一失败项为并行测试包既有文件 `PhaseB1BuildManifestAssetsE2eTest.t2_f18_05_fileProviderAuthorityAndFilePathsXmlCoverExportDirectories`（Robolectric 下 `FileProvider.getUriForFile` 抛出 `IllegalArgumentException`），未修改并行测试文件。
- **Debug APK 产物**：`app/build/outputs/apk/debug/app-debug.apk`（`19,921,598` 字节）
- **Lint 检查**：`0` errors，`76` warnings（`HighSamplingRate` 1、`AndroidGradlePluginVersion` 3、`GradleDependency` 57、`ObsoleteSdkInt` 1、`UnusedResources` 13、`MissingApplicationIcon` 1）。
- **仪器测试说明**：当前环境未连接真机或 Android 模拟器，未运行 `connectedDebugAndroidTest`；UI 交互与 Room/DataStore 持久化已通过 Robolectric SDK 34 完成验证。

## 验证记录（2026-11-28 — M2 Iteration 2 加固）

- **缺陷修复与加固内容**：
  - `MonitorViewModel.kt`：修复零样本第二次会话停止写入幽灵重复会话竞态（`stopMonitoring` 与 `beginProviderSession` 同步清理缓冲、引入 `sessionToken` + `sessionLock` 及同步取消 `collectionJob`）；修复 `toggleDayPeriod()` 与夜间（`22:00–05:59`）待机评价忽略 `dayPeriod` 问题（`applyEvaluationPeriod` 同步联动 `NOISE`/`VIBRATION` 国标时段）；守卫 `NaN`/`Infinity`（`updateControlDistance`、`saveCalibrationSettings`、`updateThresholds`、`previewThresholds`）及负值噪声手工录入；滑块拖动仅实时更新预览，松手 `onValueChangeFinished` 写入 DataStore；串联 `pendingStopJob?.join()` 消除快速 `stop -> start` 竞态。
  - `NoiseSensorProvider.kt`：修复 `PcmRingBuffer.write()` 负偏移越界与 `Int.MAX_VALUE` 长度整数溢出；将 `createSession()` 移入 `try/finally` 确保 `activeJob` 必清；`stopRequested` 收敛至单次 `SessionGuard`；`readCount == 0` 增加 `delay(5L/20L)` 退避防止空转。
  - `ManualInputProvider.kt` / `ManualInputSheet.kt` / `ControlShellScreen.kt` / 弹窗与抽屉：拒收负值噪声与非有限/非正电磁频率，前端输入校验拦截 `"NaN"`/`"Infinity"`；`r = 1.0 m` 衰减格式化去除 `"-0.0 dB"`；为 `CalibrationSheet`（含 `.zIndex(20f)`）、`ManualInputSheet`、`StationPickerSheet`（含 `.zIndex(20f)`）与 `EcoSenseDrawer` 内容容器添加透明点击吸收层防止穿透。
- **执行命令**：`.\gradlew.bat testDebugUnitTest --tests "com.ecosense.app.core.*" --tests "com.ecosense.app.feature.*" assembleDebug lintDebug --rerun-tasks --console=plain`（工作目录：`项目根目录`）
- **退出码**：`0`（`BUILD SUCCESSFUL in 1m 45s`，`57 actionable tasks: 57 executed`）
- **单元测试与 Robolectric UI 测试结果**（M1 31 项 + M2 31 项 = **62/62 通过**，0 失败，0 错误，0 跳过）：
  - M1 回归（31/31）：`NoiseControlModelTest`（4/4）、`AcousticsEngineTest`（5/5）、`StatisticsEngineTest`（4/4）、`IdwInterpolatorTest`（4/4）、`StandardsEvaluatorTest`（10/10）、`EcoSenseDatabasePersistenceTest`（4/4）
  - M2 全量（31/31）：
    - `NoiseSensorProviderTest`（8/8）：原 5 项 + 新增 `PcmRingBuffer` 负偏移/`Int.MAX_VALUE` 边界、`createSession()` 抛错清理 `activeJob`、`read() == 0` 退避防空转
    - `SensorProviderRegistryTest`（5/5）：原 4 项 + 新增 `ManualInputProvider` 拒收负值噪声与 `NaN` 频率（允许负值温度）
    - `MonitorViewModelTest`（9/9）：原 5 项 + 新增零样本二次停止不留幽灵会话、`toggleDayPeriod()` 与 `23:00` 夜间联动 `GB 3096—2008` `45.0 dB(A)` 超限评价、`NaN`/`Infinity`/负噪声拒收、Tab 2 阈值预览/持久化与策略/衰减计算
    - `EcoSenseShellUiTest`（9/9，Robolectric Compose UI）：原 6 项 + 新增 Tab 2 阈值滑块/策略开关/距离衰减（`0.0 dB` 无负零）、`CalibrationSheet` 打开/校准开关/保存联动参考磁贴与 DataStore、`ManualInputSheet` 拦截 `"NaN"` 与负值噪声
- **Debug APK 产物**：`app/build/outputs/apk/debug/app-debug.apk`（`19,937,982` 字节）
- **Lint 检查**：`0` errors，`76` warnings
- **静态隔离检查**：`AndroidManifest.xml` 零 `INTERNET` 权限；`src/main/java` 零前景 `Modifier.blur()`；UI/Activity 零 `AudioRecord` / `core.data.local` / `core.physics` / `SensorManager` 引用。
- **仪器测试说明**：当前环境未连接真机或 Android 模拟器，未运行 `connectedDebugAndroidTest`。

## 验证记录（2026-11-28 — M2 Iteration 3 精细加固）

- **缺陷修复与加固内容**：
  - `MonitorViewModel.kt`：将 `selectFactor()`、`startOrStopMonitoring()`、`startOrStopSimulation()` 中异步 `_uiState.value.isMonitoring` / `isSimulating` 判断替换为同步 `liveStateFlow.value.isActive`（及 `liveStateFlow.value.isSimulation`），并在 Hero 状态投影（243–269 行）加入 `live.isActive && live.pollutionType == activeFactor` 守卫，彻底消除快速 `startHardwareMonitoring() -> selectFactor(LIGHT)` 引起的后台录音泄漏与跨因子读数串扰；在 `provider.observeReadings(config).collect` 正常结束（如 `AudioRecord.read() < 0`）且 `token == sessionToken.get() && liveStateFlow.value.isActive` 时，安全触发 `stopMonitoring(saveSession = true)` 重置 `liveStateFlow` 并仅在存在样本时保存汇总会话（零样本不留幽灵会话，且不破坏快速 `stop -> start` 令牌守卫）。
  - `FakeAudioCaptureFactory.kt`：为 `FakeAudioCaptureSession` 增加 `onEmptyReadCode: Int = 0` 默认参数，使有限脚本音频流在未显式注入 `ErrorCode` 时保持在线等待 `stop()`，仅在显式 `ReadResult.ErrorCode(< 0)` 或 `onEmptyReadCode = -1` 时模拟底层读取错误结束流。
  - `MonitorViewModelTest.kt` / `EcoSenseShellUiTest.kt`：新增 `selectFactorImmediatelyAfterStartHardwareMonitoring_stopsCaptureAndPreventsCrossFactorBleed` 与 `normalFlowCompletionOnReadError_resetsLiveState_withoutBreakingZeroSampleOrTokenGuards` 2 项回归测试；补充 `EcoSenseShellUiTest` Tab 2 阈值滑块 `DataStore` 持久化断言（`noiseWarningThresholdDb == 50.0`）。
- **执行命令**：`.\gradlew.bat testDebugUnitTest --tests "com.ecosense.app.core.*" --tests "com.ecosense.app.feature.*" assembleDebug lintDebug --rerun-tasks --console=plain`（工作目录：`项目根目录`）
- **退出码**：`0`（`BUILD SUCCESSFUL in 2m 7s`，`57 actionable tasks: 57 executed`）
- **单元测试与 Robolectric UI 测试结果**（M1 31 项 + M2 33 项 = **64/64 通过**，0 失败，0 错误，0 跳过）：
  - M1 回归（31/31）：`NoiseControlModelTest`（4/4）、`AcousticsEngineTest`（5/5）、`StatisticsEngineTest`（4/4）、`IdwInterpolatorTest`（4/4）、`StandardsEvaluatorTest`（10/10）、`EcoSenseDatabasePersistenceTest`（4/4）
  - M2 全量（33/33）：
    - `NoiseSensorProviderTest`（8/8）
    - `SensorProviderRegistryTest`（5/5）
    - `MonitorViewModelTest`（11/11）：原 9 项 + 新增同步 `selectFactor(LIGHT)` / 双击防竞态与 `read() < 0` 正常结束流清理及令牌守卫回归
    - `EcoSenseShellUiTest`（9/9，Robolectric Compose UI）：含 Tab 2 阈值滑块 `DataStore` 持久化校验
- **Debug APK 产物**：`app/build/outputs/apk/debug/app-debug.apk`（`19,937,982` 字节）
- **Lint 检查**：`0` errors，`76` warnings
- **仪器测试说明**：当前环境未连接真机或 Android 模拟器，未运行 `connectedDebugAndroidTest`。

## 验证记录（2026-11-28 — M2 Iteration 4 修复与验证）

- **缺陷修复与验证内容**：
  - `MonitorViewModel.kt`（767–775 行）：在 `submitManualMeasurement()` 参数合法性校验通过后、切换 `activeFactorFlow.value = type` 前，若 `liveStateFlow.value.isActive` 为真，则同步调用 `stopMonitoring(saveSession = true)` 并等待 `pendingStopJob?.join()`，防止在活动监测（如硬件噪声采集）期间手动录入其他物理因子后遗留后台孤儿采集任务；无效输入（如 `NaN`、负值噪声、非法频率）仍优先被拒收而不中断当前采集。
  - `MonitorViewModelTest.kt`（676–755 行）：新增 `submitManualMeasurement_whileMonitoringActive_rejectsInvalidWithoutStopping_andStopsCaptureOnValidSubmission` 回归测试，验证活动 `NOISE` 采集期间提交无效 `LIGHT` 手动值不中断采集，提交有效 `LIGHT` 手动值后 `activeFactor == LIGHT`、`isMonitoring == false`、`noiseProvider.hasActiveJobForTests() == false`，且原有 `SENSOR` 会话与新 `MANUAL` 测量记录均完整持久化至 Room。
- **执行命令**：`.\gradlew.bat testDebugUnitTest --tests "com.ecosense.app.core.*" --tests "com.ecosense.app.feature.*" assembleDebug lintDebug --rerun-tasks --console=plain`（工作目录：`项目根目录`）
- **退出码**：`0`（`BUILD SUCCESSFUL in 2m 6s`，`57 actionable tasks: 57 executed`）
- **单元测试与 Robolectric UI 测试结果**（M1 31 项 + M2 34 项 = **65/65 通过**，0 失败，0 错误，0 跳过）：
  - M1 回归（31/31）：`NoiseControlModelTest`（4/4）、`AcousticsEngineTest`（5/5）、`StatisticsEngineTest`（4/4）、`IdwInterpolatorTest`（4/4）、`StandardsEvaluatorTest`（10/10）、`EcoSenseDatabasePersistenceTest`（4/4）
  - M2 全量（34/34）：
    - `NoiseSensorProviderTest`（8/8）
    - `SensorProviderRegistryTest`（5/5）
    - `MonitorViewModelTest`（12/12）：原 11 项 + 新增活动采集期间手动录入边界回归测试
    - `EcoSenseShellUiTest`（9/9，Robolectric Compose UI）
- **Debug APK 产物**：`app/build/outputs/apk/debug/app-debug.apk`（`19,937,982` 字节）
- **Lint 检查**：`0` errors，`76` warnings（`HighSamplingRate` 1、`AndroidGradlePluginVersion` 3、`GradleDependency` 57、`ObsoleteSdkInt` 1、`UnusedResources` 13、`MissingApplicationIcon` 1）
- **仪器测试说明**：当前环境未连接真机或 Android 模拟器，未运行 `connectedDebugAndroidTest`。

## 验证记录（2026-11-28 — M2 Iteration 5 修复与稳定性验证）

- **缺陷修复与加固内容**：
  - `SettingsDataStore.kt`：在 `settingsFlow`（`dataStore.data`）上增加针对 Windows NTFS `OkioStorage` 并发 `atomicMove` 瞬态 `FileNotFoundException` 的有界 `.retryWhen` 恢复（最多重试 5 次、每次间隔 `15 ms`），不掩盖持久化真实错误。
  - `MonitorViewModelTest.kt`（488–504 行）与 `EcoSenseShellUiTest.kt`（284–287 行）：移除 `while (dataStore.settingsFlow.first()...)` 与 `composeRule.waitUntil { runBlocking { dataStore.settingsFlow.first()... } }` 轮询循环，改用写入前预订阅单收集器 `async(start = CoroutineStart.UNDISPATCHED) { dataStore.settingsFlow.first { ... } }`（UI 测试中运行于 `Dispatchers.IO`），彻底消除 Windows DataStore 并发读写竞态并保留全部严格断言。
  - `MonitorUiState.kt`、`MonitorViewModel.kt`、`ManualInputSheet.kt`、`CalibrationSheet.kt`、`MainActivity.kt`：新增向后兼容的 `isSubmittingManual` / `isSavingCalibration` 状态位与 `AtomicBoolean` + `Job` 并发防护；`submitManualMeasurement` 校验通过后同步停止活动监测、捕获 `pendingStopJob`、立即切换 `activeFactorFlow.value = type`、锁定目标测点、同步关闭 `showManualInputSheet` 并置 `isSubmittingManual = true`，协程挂起结束后不再覆写 `activeFactorFlow`；`beginProviderSession` 在校验令牌前串联等待 `prevStop?.join()` 与 `prevManual?.join()`；`saveCalibrationSettings` 同步关闭弹窗并防止重复提交；`ManualInputSheet` 与 `CalibrationSheet` 在校验通过后即时禁用提交按钮；`onCleared()` 清理 `manualSubmitJob`、`calibrationSaveJob` 与原子标志。
  - 新增 4 项并发回归测试：`MonitorViewModelTest`（3 项：阻塞 `stop()` 下双击 `submitManualMeasurement` 仅写 1 条 `MANUAL` 且后续顺序录入正常、`stopJobToAwait?.join()` 挂起期间并发 `startOrStopMonitoring()` / `selectFactor(THERMAL)` 不遗留孤儿采集且不覆写目标因子、`saveCalibrationSettings` 双击立即关窗并仅持久化首份有效配置）与 `EcoSenseShellUiTest`（1 项：单次手势连击 `manual_save_btn` 仅持久化 1 条 `MANUAL` 会话与测量记录）。
- **执行命令**：
  - 连续 3 次回归：`1..3 | ForEach-Object { .\gradlew.bat testDebugUnitTest --tests "com.ecosense.app.core.*" --tests "com.ecosense.app.feature.*" --rerun-tasks --console=plain }`
  - 构建与 Lint：`.\gradlew.bat assembleDebug lintDebug --console=plain`
- **退出码**：`0`（3 次连续 `--rerun-tasks` 全部通过：`1m 15s` / `46s` / `39s`；`assembleDebug lintDebug`：`BUILD SUCCESSFUL in 59s`）
- **单元测试与 Robolectric UI 测试结果**（M1 31 项 + M2 38 项 = **69/69 通过**，0 失败，0 错误，0 跳过，10 个 `TEST-*.xml` 全绿）：
  - M1 回归（31/31）：`NoiseControlModelTest`（4/4）、`AcousticsEngineTest`（5/5）、`StatisticsEngineTest`（4/4）、`IdwInterpolatorTest`（4/4）、`StandardsEvaluatorTest`（10/10）、`EcoSenseDatabasePersistenceTest`（4/4）
  - M2 全量（38/38）：
    - `NoiseSensorProviderTest`（8/8）
    - `SensorProviderRegistryTest`（5/5）
    - `MonitorViewModelTest`（15/15）：原 12 项 + 新增 3 项并发回归测试
    - `EcoSenseShellUiTest`（10/10，Robolectric Compose UI）：原 9 项 + 新增双击保存仅写单条手动记录回归测试
- **Debug APK 产物**：`app/build/outputs/apk/debug/app-debug.apk`（`20,132,247` 字节）
- **Lint 检查**：`0` errors，`76` warnings（`Lint Report: 76 warnings`）
- **仪器测试说明**：当前环境未连接真机或 Android 模拟器，未运行 `connectedDebugAndroidTest`。

## 验证记录（2026-11-28 — M2 Iteration 6 触控防穿透加固与回归验证）

- **缺陷修复与加固内容**：
  - `MainActivity.kt`（`EcoSenseRoute`）：在 `modalSheetsContent` 中为 `CalibrationSheet.onSave` 与 `ManualInputSheet.onSubmit` 增加同步触发的 `postSaveGuardActive`（由 `LaunchedEffect(postSaveGuardSeq)` + Compose `withFrameNanos` 维持 `250 ms` 帧时钟保护窗口）并联动 `uiState.isSubmittingManual || uiState.isSavingCalibration`，在弹窗同步关闭后以 `zIndex(21f)` 全屏 `.pointerInput(Unit)`（`PointerEventPass.Initial` `consume()`）透明遮罩吸收快速连击的第二次触控事件，防止误触底栏 `nav_control` 导致页签从 `MONITOR` 跳变至 `CONTROL`；不修改 `MonitorViewModel` / `MonitorUiState` 同步关窗语义，非法输入不触发该遮罩。
  - `FakeAudioCaptureFactory.kt`：新增可选 `onStopHook: (() -> Unit)? = null`，用于 UI 测试模拟 `AudioCaptureSession.stop()` 阻塞场景。
  - `EcoSenseShellUiTest.kt`：更新 `manualInputSheet_doubleTapSave_persistsSingleManualSession` 断言连击后仍保留在 `EcoSenseTab.MONITOR` 且保护窗口结束后点击 `nav_control` 正常切换；新增 `manualInputSheet_doubleTapSaveWithBlockedStop_absorbsSecondTapAndAllowsSubsequentNav`、`manualInputSheet_doubleTapSaveImmediate_absorbsSecondTapPersistsOnceAndAllowsSubsequentNav` 与 `calibrationSheet_doubleTapSave_absorbsSecondTapPersistsOnceAndAllowsSubsequentNav` 3 项防穿透回归测试。
- **执行命令**：
  - 连续 2 次回归：`1..2 | ForEach-Object { .\gradlew.bat testDebugUnitTest --tests "com.ecosense.app.core.*" --tests "com.ecosense.app.feature.*" --rerun-tasks --console=plain }`
  - 构建与 Lint：`.\gradlew.bat assembleDebug lintDebug --console=plain`
- **退出码**：`0`（2 次连续 `--rerun-tasks` 全部通过：`1m 20s` / `46s`；`assembleDebug lintDebug`：`BUILD SUCCESSFUL in 44s`）
- **单元测试与 Robolectric UI 测试结果**（M1 31 项 + M2 41 项 = **72/72 通过**，0 失败，0 错误，0 跳过，10 个 `TEST-*.xml` 全绿）：
  - M1 回归（31/31）：`NoiseControlModelTest`（4/4）、`AcousticsEngineTest`（5/5）、`StatisticsEngineTest`（4/4）、`IdwInterpolatorTest`（4/4）、`StandardsEvaluatorTest`（10/10）、`EcoSenseDatabasePersistenceTest`（4/4）
  - M2 全量（41/41）：
    - `NoiseSensorProviderTest`（8/8）
    - `SensorProviderRegistryTest`（5/5）
    - `MonitorViewModelTest`（15/15）
    - `EcoSenseShellUiTest`（13/13，Robolectric Compose UI）：原 10 项（含更新后的 `manualInputSheet_doubleTapSave_persistsSingleManualSession`）+ 新增 3 项 `manual_save_btn`（阻塞 `stop()` 与立即完成）及 `calibration_save_btn` `20 ms` 连击防穿透与后续 `nav_control` 恢复导航测试
- **Debug APK 产物**：`app/build/outputs/apk/debug/app-debug.apk`（`19,996,935` 字节）
- **Lint 检查**：`0` errors，`76` warnings（`Lint Report: 76 warnings`）
- **静态隔离检查**：`AndroidManifest.xml` 零 `INTERNET` 权限；`src/main/java` 零前景 `Modifier.blur()`；UI/Activity 零 `AudioRecord` / `core.data.local` / `core.physics` / `SensorManager` 引用；工作区无 `.agents/` 目录。
- **仪器测试说明**：当前环境未连接真机或 Android 模拟器，未运行 `connectedDebugAndroidTest`。
