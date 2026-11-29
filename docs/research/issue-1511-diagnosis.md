# Issue #1511 诊断工作记录

- Issue: `Open-Less/openless#1511`
- 工作区: `D:/Dev/worktrees/openless/issue-1511-android-startup-restore`
- 分支: `fix/issue-1511-android-startup-restore`
- 基础: 上游 `beta` `b471f2aa455c36306c2eba39160e1662d16171e6`
- 执行边界: 本地仅源码/静态检查；Android 编译、CI、APK、设备复现走 GitHub Actions/真实设备
- session debug log: `D:/Dev/worktrees/openless/issue-1511-android-startup-restore/.diagnostics/issue-1511-session.ndjson`

## Acceptance progress

- 当前阶段：Phase 2，首轮 review 已完成，正在修复 4 个 instrumented candidate 问题；修复完成后必须重新 review。
- 已完成：上游 `beta` 固定、独立 worktree、Issue 现场证据核对、4 个假设、5 个 probe、session NDJSON、静态 probe/schema 校验。
- 首轮 review 发现并已修复：P1 在 logger 前可能丢失；P5 无条件记录 OnceLock 注册成功；run/operation identity 固定；P4 缺少 enqueue/ACK failure terminal record。
- 待完成：复核修复后的静态契约、独立二次 review、instrumented artifact、首次设备复现、单变量修复、修复版复现、最终 review、Actions CI/桌面/移动产物、推送后 Issue 测试通知。
- 当前下一动作：验证四项 review 修复并冻结 candidate，随后重新触发独立 review。

## Phase 0：scope

### 原始症状

Android 主窗口持续停在“正在启动 OpenLess…”。Activity/WebView/React 已加载，但前端到原生的 invoke 长时间无回复；force-stop 后冷启动仍复现。

### 环境

Huawei LYA-AL00，Android 10；安装 `2.0.3-Beta.3+build.noask.20261123`，versionCode `2000003`，WebView provider Huawei `114.0.5.302`。

### 最小触发与结果信号

冷启动 `OpenLessBackendWarmupActivity`，等待启动完成和最小只读 invoke。通过条件：backend 达到 ready/running，且 `get_platform_capabilities` 与 `plugin:app|version` 在观察窗口内返回；失败条件：启动页持续显示、invoke 无回复或只有请求无响应应用事件。

Issue 提供的 3–4 秒观察窗口是现场观察窗口，不把它升级为未经文档确认的产品 SLA。

### 反馈回路

已有一次真实设备反馈回路，但当前没有本候选版本的 instrumented artifact、NDJSON probe 收集或固定版复现。

## Phase 0A：正常行为模型与既有证据语义审查

| ID | 正常行为契约 | 来源 | 通过/失败信号 |
|---|---|---|---|
| N1 | 冷启动最终必须完成 backend startup，并让只读 IPC 返回；启动页不能无限停留。 | 用户报告的预期结果 + `mobile_runtime.rs` 的 `start()` 返回后才进入事件/Android 注册路径 | startup completion + IPC response；期限暂为 Issue 观察窗口，严格 SLA `UNVERIFIED` |
| N2 | 需要 Host/runtime effects 的恢复只能在 host 已绑定、可完成主线程确认的条件下运行；不得在尚未可服务的阶段永久等待。 | `bind_restore_runtime_effects()`、`RestoreHost::apply_target()` 源码契约 | host binding、callback enqueue、callback acknowledgement、恢复 terminal event 的顺序 |
| N3 | `incompleteMutations`/pending restore 的恢复栅栏必须保留；普通运行时 admission 不能越过未完成恢复。 | `cloud_sync_e2ee_store::is_recovering/ensure_runtime_available` 及恢复代码注释 | recovery begin/commit 或明确失败；不得通过删 journal、清数据、提前 ready 绕过 |
| N4 | 启动失败或恢复失败必须产生可返回的结构化结果，不能只留下前端请求无回复。 | Core `start()` 返回值、Tauri invoke/启动错误边界 | startup error/IPC error 可观测；不是无界等待 |

### 既有证据语义结果

- **N1：VIOLATION。** Issue 现场观察到页面已加载但启动未完成，多个只读 invoke 在 3–4 秒窗口内无回复；这是用户可见结果契约的直接违反。证据：Issue #1511 正文步骤 1–3。严格产品 deadline 未定义，因此结论限定为“在报告观察窗口内违反进度/终止契约”。
- **N2：SUSPICIOUS。** 源码存在 `block_on(Core::start)` 与 `run_on_main_thread` 等待链，且 Issue 观察到 APP_HANDLE 未注册；但没有 owned task 在 ACK 点的直接线程栈，不能确认完整互等。
- **N3：NO_VIOLATION_OBSERVED / runtime coverage incomplete。** Issue 观察到 `incompleteMutations=1`，说明恢复需求存在；没有证据表明代码绕过恢复栅栏。恢复未完成本身不是 N3 违反，反而要求保留栅栏。
- **N4：VIOLATION。** 现场表现为请求长期无回复，而非明确结构化 startup/IPC error；缺少 terminal event 的覆盖由 Issue 的 native 跟踪支持，但当前没有本候选版的 probe 覆盖。

既有日志中的 `AppHandle not yet registered` 是可能原因、也可能是启动顺序的伴随结果；不能单凭错误文本确认根因。没有 panic、异常码、faulting module、dump 或完整 native stack，不能将根因归为 WebView/音频驱动/Rust panic。

## Phase 1：可证伪假设

| ID | Hypothesis | Falsifiable prediction | If true, what change would make the bug disappear? | Probe IDs |
|---|---|---|---|---|
| H1 | Android setup 在事件循环 ready 阶段同步 `block_on(Core::start)`；恢复流程等待同一主线程 ACK，形成互等。 | P1/P2/P4 会出现 setup/start 已开始、恢复任务已进入、main-thread callback 已入队但未 ACK，且 startup completion/IPC response 缺失。 | 先完成 Android bridge/host 注册，再把 Core startup 从 setup 的同步等待边界移出；保持恢复栅栏和明确 ready/failed 状态。 | P1, P2, P4, P5 |
| H2 | `APP_HANDLE`/Android backend/coordinator 注册晚于 Core startup，导致恢复或 IPC 路径在启动期间使用未注册句柄。 | P1/P2 显示 recovery/host effect 发生在 P5 的 Android registration 之前，并伴随结构化 host/handle unavailable 结果或无终态。 | 将所需的 Android registration 提前到 startup admission 前，或让恢复明确等待可服务 registration，而不是永久等待。 | P1, P2, P5 |
| H3 | owned task 被派发但没有真正获得 executor poll，问题在 task spawner/runtime 生命周期，而非主线程 ACK。 | P2 会显示 spawn requested，但 P3 的 owned-task-enter 不出现；P4 也不会出现 callback enqueue。 | 修正恢复任务使用的 spawner/runtime 边界，使 owned task 可运行；不修改恢复数据保护。 | P2, P3, P4 |
| H4 | `incompleteMutations`/journal 恢复本身在 native reconcile 前卡住或反复失败。 | P2/P3 显示恢复任务进入 journal/reconcile 阶段但没有进入 runtime-effects callback；无 callback enqueue。 | 修复具体恢复阶段的可重入/错误处理；保留恢复栅栏，不能清除 mutation 作为绕过。 | P2, P3, P4 |

每个假设都可由同一首轮运行标为 CONFIRMED、REJECTED 或 INCONCLUSIVE；首轮日志返回后必须进入具体的单变量修复尝试，不能继续无界加日志。

## Phase 2 计划

计划加入 5 个 probe 点，统一输出带 `[DEBUG-ISSUE-1511]` 标识的单行 NDJSON；只记录固定阶段、布尔值、枚举、计数和单调耗时，不记录路径、凭据、文档、URI、prompt 或用户内容：

- P1：mobile setup startup admission/completion。
- P2：`Core::start` recovery admission/terminal。
- P3：`spawn_owned` owned task dispatch/enter/terminal。
- P4：Android restore main-thread callback enqueue/ack。
- P5：Android backend/coordinator/app-handle registration 与最小 IPC request/response boundary。

不加入 sleep、retry、轮询或锁/调度改变。Probe 保留到修复版复现完成，并使用同一 session log。
