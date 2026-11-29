# LibreDeX 架构简化方案（待 Codex 评审）

> 状态：**设计草案，仅供评审；尚未批准实施**。基于 `master`（审查基线 `d87d412d2c8c`，2026-10-28）。
> 目标设备：三星 Galaxy Z Flip5 / SM-F7310；主要关注已测试的 One UI / Android 16 兼容环境。其他固件版本不能自动视为兼容。
> **请 Codex 先核对代码、指出错误、补充可行方案并完善本文档，不要立即开展大规模重构。**
> Git 工作方式参见根目录 `AGENTS.md`：如获得用户明确授权实施，直接在 `master` 修改、验证、提交；不创建开发分支或 PR。

> 2026-11-29 复核：当前源码基线为 `9bf6e1284b0bb501a4e7c5f650c5a9cf2a39ca4c`。用户将本轮优先级收敛为“未启动 / 已退出 LibreDeX 时，手机游戏尽量保持原生行为”，并明确要求先评审再修改。下方第 8 节记录这次结论；本轮不更改运行代码、不安装 APK、不重启设备。

## 1. 目标与非目标

**目标（按优先级）：**
1. **三星原生优先**：尽可能使用 `SecondaryLauncher`、`DesktopMode`、`WindowManager`、`SystemUI`、原生窗口/任务栏和输入能力；LibreDeX 只补 Z Flip5 上缺失的 DeX 启动/兼容能力。
2. **降低复杂度**：明确会话所有权，去除经过验证的重复实现、冲突状态和无用恢复路径；不增加新的抽象层/常驻服务。
3. **不增加性能负担**：有线 DeX 走物理 DP/HDMI、系统合成直出；不增加额外视频编码、GL 中转或常驻轮询。无线 Sunshine/Moonlight 独立按需启动。
4. **可用、可恢复**：插线即用；启动失败、快速拔插、锁屏、开机自动启动、退出恢复可靠；对原生系统的改动尽量可逆。

**非目标：** 不重写桌面、窗口管理器或任务栏；不统一有线/无线到同一视频渲染链路；不为了行数而删现有必要的 One UI 兼容逻辑；不在本轮引入新框架、复杂插件体系或新产品功能。

## 2. 期望的最小架构

```text
LibreDeX UI / 配置
      |
  单一逻辑 DeX 会话与状态管理
      |
  必要的 Root / Shizuku UserService + 最小 LSPosed/Vector Hook
      |
  三星原生 DeX: SecondaryLauncher / DesktopMode / WMS / SystemUI / Input
      |
      +-- 有线 DP/HDMI：系统物理显示直出（无 Sunshine 编码）
      +-- 无线 Sunshine/Moonlight：按需创建虚拟显示并硬件编码
```

“单一逻辑 DeX 会话”并不意味着禁止同时观看桌面：有线 DeX 运行时，Moonlight 如需观看**同一桌面**，应作为附加输出/观察者，而不是重复创建第二个 DeX 桌面。Codex 需先验证当前是否支持、是否应纳入最小范围；不得在未验证时承诺此能力。

## 3. 现状与待验证的复杂性

| 范围 | 代码入口 | 已观察到的风险 / 待评审问题 |
| --- | --- | --- |
| 生命周期 | `job/SessionLifecycle.java`、`job/ScreenKeepalive.java`、`job/ScreenSession.java` | 不同输出可能共享全局屏幕保活、会话标记与比例恢复；`stop()` 是否会过早清除其他仍活跃输出的状态？ |
| 有线输出 | `job/ProjectViaDp.java`、`ExternalDisplayMonitor.java`、`DpAutoSwitch.java`、`DpHotplugPolicy.java` | 启动、取消、拔插与显示 ID 变更是否都有确定状态？同一显示器启动失败后没有新 CONNECT 事件时如何恢复？ |
| 特权服务 | `job/AcquireShizuku.java`、`shizuku/UserServiceRecovery.java`、`shizuku/UserService.java` | 最近 Root Helper 存活/权限校验已加强；切勿误删。核查是否有重复探测或冗余重试，但以正确性为先。 |
| 系统兼容 | `com/dex/lspmirror/DexLayerStackHook.java`、`DexHook.java`、`caption-fix/` | 哪些 Hook 是开启 Samsung DeX 的**必要条件**，哪些仅用于旧固件/失效 workaround？是否有高频系统路径、反射或周期检查？ |
| 无线输出 | `job/SunshineServer.java`、`ProjectViaMoonlight.java`、`SunshineHostAdapter.java`、`SunshineService.java` | 官方/自定义 Sunshine 路径是否有维护重复？先做功能/稳定/性能对比，不能直接移除任一路径。 |
| 全量退出 | `job/ExitAll.java`、`State.java` | 跨有线、无线、输入、屏幕参数的退出清理是否重复、顺序是否安全？ |
| 任务清理 | `DexLayerStackHook.java`、`DpDisplayCleanupState.java`、`DpTaskCleanupPolicy.java` | 最近已修正旧 Display ID 的延迟清理并保护 Shell-owned tasks，**保留这些安全措施**；仍需真机验证。 |

> 以上是待核对的设计风险，并非均已复现。Codex 必须用文件/方法/调用路径证据区分“已证实”“推测”“已修复”。

## 4. 建议实施阶段（先评审，再逐项授权）

### 阶段 A：明确会话所有权（优先级 P1）

- 盘点 `ProjectViaDp`、`SunshineServer`、`SunshineService`、`ExitAll`、`SessionLifecycle` 的 start/stop 调用图。
- 约束“**同一时刻一个主 DeX 会话**”，允许的附加镜像/串流行为单独列明；明确谁持有显示、输入路由、屏幕保活、会话属性和宽高比修改的所有权。
- 全局恢复只发生在最后一个对应资源所有者退出时；启动失败、取消、重复 stop 必须幂等。
- **优先就地收敛已有类**，确实需要时才增加一个很小的状态对象，不引入庞大 `SessionManager` 框架。

### 阶段 B：最小化三星 Hook（优先级 P1）

- 建立 Hook 清单：注入进程/类/方法、触发频率、目的、固件兼容性、关闭开关、可替代的三星原生 API 或回调。
- 按“不可缺少 / 仅兼容回退 / 可删除（有验证依据）”分类。
- 优先研究让三星原生桌面初始化、任务栏、标题栏、窗口最小化/恢复自己接管；不要再实现相同能力。
- **特别注意**：`setExternalDesktopDisplayId()` 在目标设备有过 SecurityException 或阻断桌面 root 创建，不能因为“原生”二字就直接替换现有经验证的手动路径。
- `caption-fix/DesktopInitHook.java` 的周期检查可评估改为明确的会话事件触发，但须覆盖迟到的 SystemUI 初始化及重启恢复。
- 保持 `DpDisplayCleanupState` / `DpTaskCleanupPolicy` 对旧显示和 Shell-owned Task 的保护；禁止无证据恢复“大范围删除 Task”的旧做法。

### 阶段 C：有限恢复与低开销（优先级 P2）

- DP 自动启动失败时，不依赖再次插拔：评估**有上限、可取消、退避**的重试；用户主动停止后不能擅自重启，拔线后不得继续执行过期启动。
- Shizuku 单入口开机脚本仅是可选设备配置；保留 App 内 Root Helper 验证与失败处理。不能默认所有用户已安装脚本。
- 对正常运行路径做性能与复杂度对比：WMS Hook 命中次数、系统属性/反射调用、后台唤醒、编码/GL 管线数量、CPU/GPU/内存。
- 如优化默认显示模式，优先尊重实际显示器支持模式和三星限制，避免硬编码高分辨率导致兼容回退。

### 阶段 D：清理重复实现（优先级 P2，需 A/B/C 结论）

- 对 Sunshine 官方与自定义实现进行功能、输入法、音频、性能和稳定性对照；有确凿替代方案才减少实现数量。
- 移除不再需要的 Hook、状态字段、调试兼容路径，**分小步**并验证可回退。
- 默认 UI 只呈现“连接/启动/停止/状态”及必要设置，诊断与兼容开关放高级页；不要隐藏实际授权失败和风险。

## 5. 验收与回归要求

**功能：** 手动启动/停止；自动插线；已插线时启动 App；拔插/快速重插/显示 ID 改变；重启自动启动；原生窗口最大化、最小化、恢复、任务栏、鼠标键盘；屏幕开关；Moonlight 连接/断开；有线和无线切换；失败后的恢复与退出。

**稳定性：** 不产生重复 DeX/Root 服务；不残留鼠标绑定、黑屏、幽灵 Task、错误 display/layer stack；不能触发 system_server/SystemUI 崩溃；失败时返回可理解状态并可恢复。

**性能：** 对比同设备、同固件、同屏幕和负载下改造前后数据：有线连接到桌面可操作的耗时、空闲 CPU/内存、窗口动画帧耗时、GPU 负担、后台唤醒及电量消耗。没有数据时写“待测”，不声称性能提升。

**验证入口：** `./gradlew :xposed-stubs:test :app:testDebugUnitTest :caption-fix:testDebugUnitTest`、`python scripts/check_i18n_consistency.py`；按仓库 CI/构建文档完成 APK 构建与真机验证。单元测试成功不等于三星固件真机兼容。

## 6. 请 Codex 先完成的评审任务

1. 阅读 `AGENTS.md` 和本文档，基于**当前 master 最新源码**逐项核对第 3 节的问题，纠正过时的判断。
2. 输出 **实际调用链/状态所有权表**（DP、Moonlight、退出、异常、重连）和 **Hook 清单**；对每项给出代码路径、方法、风险级别、依据及是否值得保留。
3. 将改动分为“安全的小改动”“需真机验证的兼容改动”“暂不建议动”，给出最小改动量和回退手段；特别说明会不会引入额外常驻开销。
4. 直接**完善本方案文档**：具体到文件/方法、步骤、测试与判定标准；不同意见应写清技术理由，不要仅提出大规模重构。
5. **本阶段只做评审/文档，不修改运行时代码**；待用户认可实施范围后，再依照 `AGENTS.md` 直接提交 `master`。无需创建 PR。

## 7. 总结

**LibreDeX 管启动和退出，三星管原生桌面/窗口/输入，Sunshine 只管无线传输。**

保持原生功能和既有兼容性，不为架构形式增加层次，不以删代码行数替代性能测试。

## 8. 2026-11-29：手机游戏期间的原生行为边界评审

### 8.1 结论与证据范围

本轮实际复核了自有代码中的 DP、Moonlight、共享生命周期、UserService、显示/输入 Hook、CaptionFix、开机和退出入口，并抽查原生编码器桥接与资源释放。没有逐行审计所有第三方代码，不能宣称完整安全审计。当前目标是解决非会话期间的持续干预，而非重写三星桌面或删除所有 Hook。

设备证据：11 月 29 日 13:06、13:23、13:44 的 DropBox 记录包含 system_server 的 `Surface$OutOfResourcesException: NO_MEMORY`；13:09 有 watchdog 阻塞记录。它们证明发生过系统窗口资源分配故障和系统服务阻塞，不能仅凭 Hook 在栈中就断言 LibreDeX 是唯一根因，也不能将其直接解释为存储空间不足。13:06 的故障先于本次游戏比例补丁。最近一次完整重启的 boot reason 为 userrequested，不能据此认定该次是内核崩溃。

以下性能影响是根据执行路径判断的风险，尚无原生 / 启用模块的同游戏、同场景、同温度对照数据；不声称具体 FPS、耗电或温度改善比例。

### 8.2 已确认的代码行为及优先级

| 优先级 | 已确认行为与代码位置 | 对手机游戏 / 原生退出的含义 | 最小修正方向（待批准） |
| --- | --- | --- | --- |
| P1 | `SunshineServer.cleanupMoonlightProjection()` 先调用 `SessionLifecycle.stop()`，后调用 `CreateVirtualDisplay.powerOnScreen()`；后者在默认开启的假息屏路径中再次 `ScreenSession.setActive(true)` | 普通串流断开后，运行时会话标记可能重新变为 1；刷新率及电源键 Hook 继续把已结束的会话当作活跃会话。全量 `ExitAll` 尾部虽会再次清零，不能覆盖普通断开路径 | 亮屏恢复不得创建会话；区分幂等亮屏与模拟电源键切换。最后一个资源所有者退出后最终清零，测试普通断开和重复 stop |
| P1 | `DexLayerStackHook.sessionOrDockActive()` 把外接显示器存在也视为活跃；刷新率路径依赖此判断 | 仅插线、未启动 LibreDeX，也会改写刷新率限制；固定高刷可能增加耗电、热负担，游戏长期表现需实测 | 会话生效与显示器存在分开；默认关闭时不改任何原生刷新率决策，保留明确可选的会话内高刷设置 |
| P1 | `installVdRefreshRateHook()` 中的 `LocalDisplayDevice.setDesiredDisplayModeSpecsLocked` 回调未校验接收者是否为目标内屏，却使用 display 0 的 mode ID 和固定 120Hz 参数 | 可能把内屏模式参数写到外屏或其他物理屏；不能保证不同显示器的 mode ID 通用 | 仅处理明确属于会话的目标设备，使用该设备实际支持的模式；非会话直接返回，退出后触发原生重新计算 |
| P1 | `ProjectViaDp.stop()` 默认 `stop(true)`；镜像模式保留 `activeMirrorPresentation` 为 `plainMirrorPresentation`，并可能创建新的 plain GL mirror。`stopPlainPhoneMirror()` 只在再次启动 DP 时调用；`ExitAll.stopServices()` 仍调用默认 stop | “停止 DP”不等于停止 LibreDeX 渲染。拔线后的 Presentation 回调只 countDown，未清理 pipeline；有线镜像可能留下线程、纹理、虚拟显示状态。资源实际增长需真机计数验证 | 区分停止 DeX 后继续镜像与停止所有输出；严格退出禁止新建镜像，释放已有 Presentation/GL/VD，撤销待启动工作，并处理目标 Surface 重建 |
| P1 | `dpMirrorGuardArmed` 置真后没有对应清零；`forcePhoneMirrorLayerStack()` / Transaction Hook 恰在 configured DP 为空时把旧外屏 stack 改为 0，home-support guard 亦可继续阻止恢复；DexController guard 对非管理显示器全局拦截 | 退出 LibreDeX 后仍可能拦截原生显示 / 窗口行为，即使没有持续绘制也存在兼容风险 | 保留已有旧显示身份与请求代际校验，把这些保护限定到有界退出过程；清理结束、失败或目标消失时撤销。不能简单提前删除保护，避免旧桌面复活 |
| P1 | 防休眠回调只检查持久化 `prevent_sleep`，没有会话检查；`ScreenKeepalive` 的原超时值和 `CreateVirtualDisplay` 的尺寸修改记录只保存在 App 进程内 | 开启设置、异常死亡或恢复失败时，原生息屏/尺寸状态可能残留。设备采样时 prevent_sleep 为 0，不能将它认定为本次已复现原因 | 持久化用户偏好与运行时许可分离；保存修改前值及所属会话，失败恢复留待重试。尺寸应恢复原有 override，而非总写初始硬件尺寸 |
| P2 | `SessionLifecycle.stop(context, token)` 不核对其他活跃 token 即撤销共享保活、标记和尺寸；UserService 的 VD 是单槽资源 | DP 和 Moonlight 等同时运行或切换时，一个输出退出可能破坏另一个输出；并发附加输出当前不能视为已支持 | 首先明确互斥或共享观察者的产品语义；最小所有权记录，最后一个所有者才恢复共享状态，不新增常驻管理服务 |
| P2 | `MIRROR_TOKENS` 仅有构造时 put，没有 VD 销毁时 remove；虚拟 DeX ID 集合没有对应销毁清理 | 重建 VD 后有过期引用和身份残留。Java token 保留不等于已证明 GPU 内存泄漏 | 按 token / display ID 在销毁时撤销，清理不得越过所属会话；用重复连接后的计数验证 |

### 8.3 暂不当作已确认根因的项目

- `prepareColorFade` 的 after-hook 在原方法创建资源之后把结果改为 false，且另一回调强制 level 为 0。需要对照目标三星固件的 prepare / dismiss 和亮屏路径，才能确定是否造成遮挡或清理缺失；不直接宣称截图中的兼容性 Toast 导致黑屏。
- 本机实际 `vector.dex` 的 `XC_MethodHook.MethodHookParam.result` 访问标志为 public（0x1）。因此不能把常见 Xposed 实现的 private 字段差异认作本机已发生的 IllegalAccessError；跨运行时兼容性应另审。
- 显示器存在和最高模式的查询已经移到后台线程并有缓存；旧的“在刷新率 Hook 中同步查询 DMS”死锁风险不能直接作为当前 master 仍未修复的问题。
- `DpDisplayCleanupState` 已有旧显示请求身份、同 ID 重新启用取消和 Shell-owned task 保护，相关机制应保留。
- CaptionFix 的标题栏、任务栏和桌面初始化已有 DP 会话条件；关闭时仍有每 2 秒一次的只读检查，但这不等于持续渲染。轮询优化低于上表 P1 的行为隔离优先级。
- `SamsungDexPowerHook` 是特定 FZA1 固件缺失原生 Intent 的初始化修复，不能为追求零 Hook 直接删除。Settings 的功能入口暴露也与持续图形负载分开评估。

### 8.4 运行边界和验收顺序

目标边界：**未启动会话 / 正常停止 / 启动失败后**，不强制刷新率、不拦截电源键、不新建或保留 LibreDeX 镜像渲染；只允许有界、按资源所有者执行的退出清理。偏好开关不能独立激活系统行为。已载入的模块仍有回调分发开销，不等于模块卸载后的完全原生环境。

| 场景 | 当前入口和所有权 | 验收要求 |
| --- | --- | --- |
| 冷启动但未打开 App | system_server / SystemUI Hook 已加载，Session 标记默认无 | 日常游戏、按电源键、系统省电和自适应刷新由原生决策；必要的固件初始化修复单列 |
| 只打开 App 或只接线 | App 同步偏好；dock 判断可能激活高刷 | 未明确启动或用户未开启自动启动时，无新显示 / GL 管线，无高刷强制 |
| DP 启动 | `ProjectViaDp.startInternal` 设置 DP 标记、启动桌面 / 镜像、绑定输入，最后启动共享生命周期 | 创建成功后才提交所有权，取消/失败只能清理本代资源 |
| Moonlight 启动 | `SunshineServer` 创建会话与视频线程，UserService 持有 VD | 生命周期覆盖成功、失败和替换；旧 worker 不得使用新会话资源 |
| 普通断开 / 停止 DP | 当前 stop 既有全局恢复又有镜像续接 | 区分“继续镜像”与“完全停止”；亮屏不得复活标记，严格退出不创建资源 |
| 全量退出 / 拔线 | `ExitAll`、`DpAutoSwitch` 和 `ExternalDisplayMonitor` 触发 stop | 最终标记为 0，无旧 token / 输入绑定 / pending worker / Presentation；新接入显示不被旧清理误删 |
| App 或 Root Helper 异常死亡 | App 状态可能消失，Helper 为 daemon，运行时属性可能仍存活 | 需要明确死亡后恢复责任；不能把“下次打开 App 会清理”当作立即恢复。优先研究 Binder 死亡回调，避免新增轮询服务 |

建议分两批实施：第一批仅修复会话标记、非会话刷新率/防休眠许可、严格停止及有界清理保护；第二批才处理动态卸载 Hook、轮询替换和架构收敛。第一批也必须覆盖真实三星窗口、插拔及屏幕电源回归，不能以纯策略测试替代。

同游戏性能验收：关闭 LibreDeX 会话后，对比停用模块并重启的基线，在同分辨率、游戏画质、帧率上限和接线状态下记录帧时间/卡顿、温度、功耗、CPU/GPU 与 Surface/VD/线程计数；先等待温度接近再比较。重复启停至少 20 次，确认资源不持续增加。已有 NO_MEMORY 故障只作为稳定性回归线索，不作为已量化的性能损失。

### 8.5 本轮验证与发布状态

- 现有 8 个纯 Java 测试类通过 JUnit 4.13.2 直接运行，共 **39 项通过**；覆盖已有 DP hotplug、旧显示清理、任务保护、FZA1 Intent 初始化、Caption/桌面/任务栏策略和 stub 方法描述符。没有新增或修改测试，未测试 Android Hook 的设备行为。
- `python3 scripts/check_i18n_consistency.py` 通过：英文/中文各 427 个 key 一致。
- 完整 Gradle 测试已尝试，最终在配置 `:app` 时因缺少已配置的 Android SDK 失败（`SDK location not found`），未执行完整 Android 测试。因此不能宣称 APK 构建或完整 Android 测试通过；没有重启或终止其他任务。
- 仅更新此评审文档；运行代码、手机设置、已安装模块均未更改，未提交或推送。


### 8.6 第一批实现记录（2026-11-29）

已实施：共享投影生命周期采用资源所有者计数；普通停止后亮屏恢复不再重新激活会话；模拟息屏的电源键状态按会话代际重置；到期息屏任务检查当前所有者；严格 DP 停止不再保留或创建替代镜像管线；外屏层栈清理仅在对应显示器退休期间生效。系统显示、刷新率、防休眠和电源相关 Hook 现在要求本次启动中有活动的 LibreDeX 会话，插线或持久化偏好本身不再授权这些 Hook。

本地验证：`:xposed-stubs:test`、`:app:testDebugUnitTest`、`:caption-fix:testDebugUnitTest` 与 `:app:assembleDebug` 全部通过；APK 使用本机安装包提取的原生库构建。人工执行的策略回归还覆盖了未活动状态、过期显示 ID、退休层栈保护和会话间息屏状态重置。完整三星真机退出/重连、普通断开与游戏性能对照尚未完成；当前测试不能证明帧率或功耗改善，也不能证明停止路径兼容所有 DeX 使用场景。

本机没有与手机已安装版本相同的签名密钥，因此调试 APK 不能覆盖安装到现有应用上；未安装新 APK，也未重启手机或模块。
