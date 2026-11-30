# EcoSense 开发计划（PLAN.md）

## 0.2 版本方向

主流程调整为地点记录管理、监测与数据分析。控制页和问答入口从底栏撤下，赞赏保留按钮，相关界面暂停。后续 AI 与沙箱 Agent 能力独立规划。校园地图继续暂停。

原里程碑保留为开发记录。

## 交付策略
优先完成 **P0 最小可运行版本与可安装 Debug APK**（M1–M3），随后推进 **P1 完整课程项目**（M4–M5）与端到端加固（M6）。暂不开发 P2 扩展功能。
2026-11-29 手机实测后优先交付地点管理、顶部因子切换、遮挡修复和五种演示动画。校园地图与 IDW 热力图界面暂停。

## 里程碑拆分

| 里程碑 | 名称 | 范围与核心交付 | 依赖 | 状态 |
|---|---|---|---|---|
| M1 | `M1_Foundation_Data_Physics` [P0] | 工具链、声学/统计/IDW/噪声控制、Room 7 表、DataStore、国标规则及知识库 | 无 | 已完成 |
| M2 | `M2_UI_Shell_And_Noise_Monitor` [P0] | 三页签、侧边菜单自定义地点、顶部因子选择、统一传感器接口、噪声监测与五类教学演示 | M1 | 已完成 |
| M3 | `M3_Campus_Map_IDW_And_Noise_Lab` [P0] | 噪声治理实验室 Canvas 可视化与实验保存。虚拟校园地图与热力图暂停 | M1, M2 | 噪声治理实验室待开发 |
| M4 | `M4_P1_Multi_Sensors_And_Control_Labs` [P1] | 光/振动(FFT)/热/电磁监测与 4 个 P1 控制实验物理模型及动态 Canvas 可视化 + P1 单元测试 | M1, M2, M3 | 计划中 |
| M5 | `M5_P1_Advisor_Export_And_Docs` [P1] | 离线五段式治理助手（`问询` Tab）、历史与标准浏览器、CSV/JSON/`PdfDocument` 导出与 SAF/Share、最终文档 | M1–M4 | 计划中 |
| M6 | `M6_Final_Milestone_E2E_Hardening` [P0+P1] | 端到端验收与边界加固 | M1–M5 | 计划中 |

## P0 关键路径
`F01 + F02 + F09 + F08 (GB 3096—2008) → F03 + F04 (噪声监测) → F11 (噪声控制实验室) → F18 (Debug APK + 单测 + Lint)`

## 验收标准核对清单
- [x] AC-1：噪声距离衰减（85 dB, 1 m → 10 m = 65.0 dB）— `NoiseControlModelTest` 通过
- [x] AC-2：隔声控制（上述条件 +10 dB 插入损失 = 55.0 dB）— `NoiseControlModelTest` 通过
- [x] AC-3：等效连续声级 Leq（等时长 60 dB 与 70 dB ≈ 67.4 dB）— `AcousticsEngineTest` & `StatisticsEngineTest` 通过
- [ ] AC-4：光照衰减（P1，M4）
- [ ] AC-5：振动传递率（P1，M4）
- [ ] AC-6：热传导（P1，M4）
- [ ] AC-7：电磁传播（P1，M4）
- [x] AC-8：IDW 查询已有测点直接返回该点数值 — `IdwInterpolatorTest` 通过
- [x] AC-9：物理与插值输入合法性校验（防除零/NaN/Infinity）— `NoiseControlModelTest`/`AcousticsEngineTest`/`StatisticsEngineTest`/`IdwInterpolatorTest` 通过
- [x] AC-App1：Room 写入后重建数据库实例可正确读取历史记录 — `EcoSenseDatabasePersistenceTest` 通过
- [ ] AC-App2–5：权限与硬件兼容、参数交互、导出、离线运行（M2–M5 端到端）
- [x] AC-App6：M1 阶段 `assembleDebug`、`testDebugUnitTest`、`lintDebug` 全部通过（无外接设备，暂未跑 `connectedDebugAndroidTest`）
