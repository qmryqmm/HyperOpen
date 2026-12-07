<div align="center">

<h1>HyperOpen</h1>

<p><strong>专为小米澎湃 OS（Xiaomi HyperOS）打造的屏下指纹快捷方式深度增强 Xposed / LSPosed 模块</strong></p>

<p>
  <a href="https://github.com/qmryqmm/HyperOpen/releases/latest">
    <img alt="Latest Release" src="https://img.shields.io/github/v/release/qmryqmm/HyperOpen?label=Release&color=0d84ff&logo=github" />
  </a>
  <a href="https://github.com/qmryqmm/HyperOpen/releases">
    <img alt="GitHub Downloads" src="https://img.shields.io/github/downloads/qmryqmm/HyperOpen/total?label=GitHub%20%E4%B8%8B%E8%BD%BD&color=2ea44f&logo=github" />
  </a>
  <a href="https://github.com/Xposed-Modules-Repo/io.github.qmryqmm.hyperopen/releases">
    <img alt="LSPosed Repo Downloads" src="https://img.shields.io/github/downloads/Xposed-Modules-Repo/io.github.qmryqmm.hyperopen/total?label=LSPosed%20%E4%BB%93%E5%BA%93%E4%B8%8B%E8%BD%BD&color=7c5cff&logo=android&logoColor=white" />
  </a>
</p>

<p>
  <img alt="HyperOS Android 10+" src="https://img.shields.io/badge/HyperOS-Android%2010%2B-ff6900?logo=xiaomi&logoColor=white" />
  <img alt="LSPosed / Xposed API 82+" src="https://img.shields.io/badge/Framework-LSPosed%20%2F%20Xposed%2082%2B-5c6bc0" />
  <a href="https://github.com/miuix-kotlin-multiplatform/miuix">
    <img alt="UI: Miuix Compose" src="https://img.shields.io/badge/UI-Miuix%20Compose-00acc1" />
  </a>
</p>

<p>
  <a href="#preview">界面预览</a> ·
  <a href="#install">安装使用</a> ·
  <a href="#features">核心特性</a> ·
  <a href="#faq">常见问题</a> ·
  <a href="#build">构建说明</a>
</p>

</div>

---

**HyperOpen** 通过接管并重构系统界面（`com.android.systemui`）中的指纹长按快捷面板，将原生单调的有限扇形快捷方式升级为**蜂窝阵列、空心同心圆环、弧形扇面、系统经典扇形**四种布局样式，并集成柔光玻璃与高斯模糊双光学材质、鱼眼交互与线性马达触感、**系统快捷方式按应用分类读取与原生启动**、人脸/蓝牙解锁唤出与应用锁联动、本地多配置与在线双市场、跨用户双开直选、启动日志审计及崩溃安全守护，带来兼具澎湃原生质感与极高自由度的指纹快捷启动体验。

**如果本项目对您有所帮助，可以给我点点star哦😊**

<a id="preview"></a>

## 🎊 界面预览

<p align="center">
  <img width="90%" alt="HyperOpen 面板效果预览：柔光玻璃蜂窝、圆角矩形蜂窝、系统经典布局" src="https://github.com/user-attachments/assets/e92a5028-79b7-4394-99ee-494ce0ffc30c" />
  <br />
  <sub>柔光玻璃蜂窝 · 圆角矩形蜂窝 · 系统经典布局</sub>
</p>

<details>
<summary>📸 展开查看全部应用界面截图（参数配置 / 快捷编辑 / 在线市场）</summary>

<br />

<table>
  <tr>
    <td width="50%" align="center">
      <img alt="参数配置：布局、动效与外观材质" src="https://github.com/user-attachments/assets/db3f8845-ef27-4ce9-8318-5ac3c45ecc4d" />
      <br />
      <sub>参数配置（布局 / 动效 / 外观）</sub>
    </td>
    <td width="50%" align="center">
      <img alt="参数配置：图标、震动与柔光玻璃光学微调" src="https://github.com/user-attachments/assets/6a9c77ac-a5b6-4581-b0af-d99eb9b32fea" />
      <br />
      <sub>参数配置（图标 / 震动 / 柔光玻璃微调）</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img alt="快捷项目管理与在线快捷市场" src="https://github.com/user-attachments/assets/0bf6a252-7d4c-427e-884e-bd9c623bd6ce" />
      <br />
      <sub>快捷项目 &amp; 在线快捷市场</sub>
    </td>
    <td width="50%" align="center">
      <img alt="快捷方式参数设置、图标库与提示文字样式" src="https://github.com/user-attachments/assets/e273a06f-058a-4736-b5de-4e7af74a4bc0" />
      <br />
      <sub>快捷方式编辑（动作 / 图标 / 文字提示）</sub>
    </td>
  </tr>
  <tr>
    <td colspan="2" align="center">
      <img width="50%" alt="配置管理与在线配置市场" src="https://github.com/user-attachments/assets/899fbe97-27c0-4446-96cf-4674100aee3e" />
      <br />
      <sub>配置管理 &amp; 在线配置市场</sub>
    </td>
  </tr>
</table>

</details>

---

<a id="install"></a>

## 📦 环境要求与安装使用

### 环境要求
- **系统版本**：小米澎湃 OS（Xiaomi HyperOS，Android 10 / API 29 及以上），设备需支持屏下指纹并已在系统设置中开启指纹快捷功能。
- **框架环境**：已安装 **LSPosed**（推荐）或其他兼容 Xposed API 82+ 的框架。

### 权限说明

| 权限 | 是否必需 | 用途说明 |
| :--- | :---: | :--- |
| **Root 权限** | 可选 | 设置页「重启系统界面」一键生效、Root Shell（`su -c`）指令执行、跨用户受限 Activity 兜底唤醒，以及系统快捷方式未挂载/受限时的 Root ABX 兜底读取与拉起 |
| **存储读取权限** | 可选 | 在应用内 1:1 实时预览页加载并显示当前系统真实桌面壁纸 |
| **网络权限** | 可选（按需） | 仅在主动打开「配置市场 / 快捷市场」浏览、导入或上传时联网；SystemUI 宿主进程与日常离线使用完全零联网 |

### 使用步骤
1. 前往 [GitHub Releases](https://github.com/qmryqmm/HyperOpen/releases) 或 [LSPosed 模块仓库](https://github.com/Xposed-Modules-Repo/io.github.qmryqmm.hyperopen/releases) 下载最新版本的 APK 并安装。
2. 确认已在系统设置中开启指纹快捷功能（通常位于「指纹、人脸与密码 → 快捷功能」）。
3. 打开 **LSPosed 管理器**，启用 **HyperOpen** 模块，并勾选作用域：**系统界面 (`com.android.systemui`)**。
4. 打开 **HyperOpen** 应用，按喜好调整视觉参数与快捷方式（也可在配置市场或快捷市场一键预览并导入社区方案）。
5. 在模块「设置」页点击 **「重启系统界面」**（或通过 LSPosed 重启 SystemUI 作用域）完成首次挂载。
6. 使用指纹解锁手机时，**保持手指按压在指纹传感器区域**即可唤出 HyperOpen 快捷面板，滑动至目标图标松手即可触发。
   > 💡 **提示**：首次挂载生效后，日常修改快捷方式或调整外观参数均通过跨进程 Provider 与广播**实时热生效**，无需再次重启系统界面。

---

<a id="features"></a>

## ✨ 核心特性

| 模块 | 核心亮点 |
| :--- | :--- |
| **🎨 四种布局与鱼眼交互** | 支持**蜂窝阵列、空心同心圆环、弧形扇面、系统经典扇形**四种布局；空心圆环支持 1~6 项扇区触发；全布局连续鱼眼缩放、聚合文件夹与拖拽排序 |
| **✨ 双光学材质与光学微调** | **柔光玻璃（液态玻璃）**与**高斯模糊**双材质引擎，支持折射率（IOR）、边缘厚度、漫反射与微晶浓度等底层微调；不支持柔光玻璃的机型自动降级并智能补偿模糊半径 |
| **🎞️ 独立动效与线性马达触感** | 面板展开/收起与文件夹子项动效独立调节；独立「震动」页支持 **HyperOS 原生线性马达波形库**、多种预设与自定义时长，展开与滑动反馈分离控制 |
| **🔓 全场景唤出与应用锁联动** | 解锁等待时长可调（`0 ~ 2000 ms`）并支持跳过 600ms 加载圆环；支持**人脸 / 蓝牙停留锁屏唤出**、屏蔽蓝牙解锁 Toast 及**指纹 / 人脸 / 蓝牙联动解锁应用锁** |
| **🛒 本地多配置与在线双市场** | 支持多套本地配置管理与 JSON 导入导出；内置**配置市场**（纯外观 + 可选配套快捷包）与**快捷市场**（单项 / 快捷包），支持纯内存沙箱临时预览与一键测试 |
| **⚡ 系统快捷方式、多动作与双开直选** | 支持**按应用分类读取系统桌面固定与各应用长按快捷方式**（支持专属图标导入与原生拉起）；同时支持应用、Activity（内置浏览器）、Intent URI、Root Shell 与十余项高频官方预设；自动探测**应用双开 / 手机分身**空间并联动目标用户 |
| **🎯 三套 278 款矢量图标库** | 内置 **Miuix（125）+ Glass 精选（24）+ Remix（129）** 三套矢量图标库，支持 5 档线宽、图标前景色与纯色底垫解耦配置、单快捷方式独立裁切 |
| **🖼️ 1:1 壁纸预览与启动日志** | 加载系统真实桌面壁纸全屏交互预览，所见即所得；内置最近 100 条**快捷方式启动日志**，快速排查双开权限、Intent 与 Shell 异常 |
| **🛡️ 崩溃安全守护与原生 UI** | **SafetyGuard 安全模式**在异常崩溃时即时拆解 Hook 恢复原生，支持 Direct Boot 开机生效；基于 **Miuix Compose** 打造，支持深浅色、Monet 动态取色与实时毛玻璃顶底栏 |

<details>
<summary>📖 展开查看完整功能说明与底层技术细节</summary>

<br />

### 1. 四种布局样式、扇区裁决与智能文件夹
- **四种布局样式自由切换**：
  - **蜂窝阵列布局**（默认）：打破原生数量限制，多个快捷项目以中心对称的圆形蜂窝结构紧密排布；
  - **空心同心圆环布局**：中心保持留空，图标沿单圈同心圆环排布；
  - **弧形扇面布局**：150° 弧带排布，单弧放不下时自动转为双弧；
  - **系统经典扇形布局**：对齐 MIUI / HyperOS 原生 45° / 60° 扇带排布与直线飞入风格，支持复用系统原生精准扇区多边形选中算法（也可切换为欧氏距离）并独立调节展开半径尺度。
- **扇区触发模式（空心圆环专属）**：快捷方式 1 ~ 6 个时启用，圆内为中心取消区，圆外按数量均分为等角度扇形，滑入即选中；分隔虚线的颜色、透明度、虚线节奏、粗细及高亮效果均可调，且向视界外延伸至屏幕边缘；7 个及以上自动回退常规同心圆环。
- **几何联动与紧凑度分离**：「图标数量」滑块上限与显示区域直径、图标尺寸、间距等几何参数实时联动钳制（弧形扇面与系统经典扇形不受蜂窝拥挤上限限制）；主面板与文件夹子项紧凑程度支持独立调节（均支持负值紧凑）。
- **动态鱼眼缩放**：手指滑动时，焦点与邻近图标呈现连续鱼眼放大、透明度过渡与 Z 轴自动置顶防遮挡。**「鱼眼最大放大倍率」在全部布局下生效**，文件夹展开后的二级气泡同样走完整鱼眼曲线；真机容器与预览页统一由 `BubbleInteractionHelper` 处理鱼眼、扇区裁决与安全边界计算。
- **智能文件夹收起判定（`FolderKeepAliveZone`）**：真机与预览共用一套保活几何，采用「父图标核心保活圈 + 子项迟滞保活圈 + 父→子胶囊走廊 + 相邻子项桥接走廊」替代单一 360° 大圆，减少向无子项方向滑出时的拖曳距离并保留反向缓冲；空心圆环扇区模式下额外提供单调收缩的动态远程护航走廊。
- **可视化拖拽排序**：在「快捷项目」页内嵌整体预览，支持长按图标直接拖拽排序并实时磁吸保存。

### 2. 可调动效与独立震动触感
- **五分页清晰结构**：参数配置页划分为「布局 / 动效 / 外观 / 图标 / 震动」，布局页与动效页均按「面板」和「图标 / 文件夹」分组管理。
- **面板与文件夹动效**：
  - 面板支持独立调节展开动画（原生直线 / 弹性绽放 / 淡入缩放）、收起动画（向心收拢 / 淡出缩小 / 选中回弹 / 原生直线回收）、时长、错峰及选中回弹倍率，并具备快速连按防竞态死锁保护；
  - 文件夹子项以单圈连续圆弧居中排布（默认背离指纹展开），显示范围、方向/自定义相对角度、最小间距、子项尺寸、展开压暗过渡及弹出/收拢动画（弹性扇形 / 原生直线 / 原地缩放 / 波浪）均可自由配置。
- **独立震动触感反馈**：面板展开震动与手指滑动吸附震动支持**完全独立配置**，提供 **HyperOS 系统原生线性马达波形库**（支持多种原生波形选择）、清脆短震（Tick）、标准点按（Click）、浑厚重按（Heavy）、双脉冲及自定义时长与强度，并支持反向制动煞停脉冲微调。

### 3. 双光学材质与多维高斯模糊渲染
- **双材质引擎与底层光学微调**：
  - **高斯模糊材质**：实时局部毛玻璃渲染，通透还原背景色彩层次，配置修改后首次展开即刻生效；
  - **柔光玻璃材质（液态玻璃）**：具备次表面立体散射、菲涅尔动态梯度描边与选中激活外发光动效，支持对齐系统原生的默认预设或自定义微调 **透镜折射率（IOR）、边缘光学厚度（Thickness）、表面漫光反射强度（Specular）、雾面微晶底色浓度（Matte Alpha）** 等底层参数；不支持柔光玻璃的机型应用相关配置时**自动降级为高斯模糊并智能补偿模糊半径**。
- **解耦气泡材质与留白比例**：图标气泡材质开关与内部留白比例解耦，支持开启气泡材质的同时将留白设为 `0%` 紧贴图标本体；组件级材质参数支持一键跟随全局。
- **全方位视觉参数与跨版本容错**：支持全屏模糊遮罩强度、全屏压暗、圆形显示区域底衬与独立模糊半径、垂直偏移量（Offset Y）、鱼眼影响半径及顶部提示胶囊样式调节；运行时按「方法名 + 参数个数」探测并缓存系统 `BlurUtils#applyBlur` 双签名，全屏模糊与压暗独立容错。

### 4. 指纹、人脸、蓝牙唤出与应用锁联动
- **等待阈值可调 & 跳过加载圆环**：通过局部 Hook `MiuiGxzwManager#dismissGxzwView` 在面板展开瞬间重调度 `QuickOpenView` 的 `mShowRunnable`（避免全局 Hook `Handler#postDelayed` 的全进程开销），支持自定义解锁后按住等待时长（`0 ~ 2000 ms`，默认 `500 ms` 保持原生判定，`0 ms` 立即弹出），并可跳过系统自带 600ms 圆环加载动画。
- **人脸 / 蓝牙停留锁屏唤出**：开启后，在人脸识别或信任蓝牙 / 可信设备解锁停留在锁屏界面时，长按指纹区域同样可正常唤出快捷面板。
- **指纹 / 人脸 / 蓝牙联动解锁应用锁**：适配原生指纹快捷面板与应用锁的联动逻辑，从快捷面板启动受应用锁保护的应用时可联动解除应用锁，并支持按指纹主开关及人脸 / 蓝牙场景细分控制。
- **屏蔽蓝牙设备解锁 Toast**：支持在 SystemUI 进程内定向拦截 `miui_keyguard_ble_unlock_succeed_msg` 对应的 `Toast.makeText`，不干扰关键解锁流程且兼容多版本系统界面与多语言。

### 5. 配置管理与在线双市场（配置市场 + 快捷市场）
- **多套本地配置管理**：支持多套配置的新建、复制、重命名、拖拽排序、JSON 导入/导出，支持**「仅应用快捷方式」**或应用完整配置，智能识别未保存改动；配置详情支持文件夹子项展开预览。
- **在线配置市场与快捷市场**：
  - **配置市场**：专注纯外观参数共享（与快捷方式解耦），可关联推荐配套快捷包；支持「仅预览外观」或「与配套快捷包一起预览」，应用或保存时均可自主勾选是否包含配套快捷包；
  - **快捷市场**：支持「单个快捷方式」与「快捷包」分类上传与筛选（含 `SHORTCUT` 系统快捷方式类型筛选与索引搜索，并对 `pinned` 桌面固定快捷方式标记本机绑定提示），支持搜索快捷包内的顶层项与文件夹子项，详情页自动展开命中文件夹。
- **身份体系与沙箱安全体验**：支持一设备一作者绑定、官方认证徽章与作品管理；市场配置均在**纯内存沙箱**中临时预览（不污染本地配置），快捷项支持一键「启动测试」（Root / Shell 等高危动作带明文参数展示与二次确认）。
- **高可用市场后端**：基于 Cloudflare Workers + D1 构建（详见 [market-backend/README.md](market-backend/README.md)），具备边缘缓存与动态 `ETag` 304 协商、D1 单事务原子限流、加盐 IP 哈希（`IP_HASH_SALT`）、严格管理端 CORS 与 `/admin` 审核台 CSP 防护。

### 6. 系统快捷方式原生读取、跨用户双开与 Root Shell 引擎
- **系统快捷方式按应用分类读取与原生启动**：
  - **双入口一键导入**：在「快捷项目 → 从系统快捷方式添加」或编辑页选择「系统快捷方式（`SHORTCUT`）」即可浏览本机全部应用注册的桌面固定（Pinned）与长按（动态 / 静态）快捷方式（自动排除聊天通知缓存噪点）；按应用折叠分组并将包含桌面固定的应用置顶，支持 `全部 / 桌面固定 / 应用长按 / 双开分身` 筛选、关键字搜索及可选导入快捷方式专属高清图标。
  - **SystemUI 免 Root 代理 + Root ABX 双通道**：模块挂载后通过经 `SettingsProvider` 鉴权的拉取式桥接由 SystemUI 调用 `LauncherApps.getShortcuts`（含 `FLAG_MATCH_PINNED_BY_ANY_LAUNCHER` 跨桌面可见性）与 `startShortcut` 原生拉起（天然兼容非导出组件，并支持接入应用锁联动与启动日志）；未重启 SystemUI 或遇系统限制时，自动通过内置 `AbxXmlDecoder` 以 Root 解码系统 `ABX` 二进制 XML 补充桌面固定项与兜底测试拉起。
- **多类型动作与官方预设**：支持启动任意已安装应用、启动 Activity（内置 Activity 浏览器自动填参，结构化 Action / Data / Component / Package / Extra 编辑）、Intent URI、Shell 指令及内置十余项高频预设（微信/支付宝扫一扫、付款码、收款码、乘车码、相机、手电筒等）。
- **跨用户空间（双开 / 手机分身）直选与可靠执行**：自动探测本机双开 / 分身用户空间并实时检测安装状态；应用与 Activity 选择器内置**「双开 / 分身」分页**，选中即自动联动目标用户；免 Root 启动优先通过 `LauncherApps` 直启目标用户，Root 启动 Activity 按目标用户空间解析组件。
- **Root Shell 执行引擎与锁屏防冻结桥接**：采用标准 `ProcessBuilder("su", "-c", cmd)` 调用并内置多路径兜底与换行清洗，良好兼容含中文参数、双引号及复杂 Intent 的命令；锁屏状态下通过 `SettingsProvider` 跨进程保活桥接与并发线程池执行，避免串行阻塞。
- **顺手编辑流**：编辑页保存后不强制退出，可连续微调并随时点击「启动测试」验证；退出排版页时弹窗提醒未保存改动。

### 7. 三套矢量图标库、样式解耦与 1:1 实时壁纸预览
- **三套矢量图标库（共 278 款）**：
  - **Miuix 官方图标库（125 款）**：原生 Miuix 风格，支持 **5 档线条粗细**；
  - **Glass 精选图标库（24 款）**：HyperOS Glass 风格，覆盖 AI 扫描、小爱、勿扰/静音、支付卡证、投屏、设备连接等高频场景，支持 **5 档线条粗细**；
  - **Remix 图标库（129 款）**：24×24 原生 PathData，默认快捷项全量采用矢量图标，跨进程一致渲染。
- **图标样式精细化与 HSV 取色**：矢量图标前景色、圆形纯色底垫颜色与连续不透明度（`5% ~ 100%`）完全解耦，搭配原生 HSV 取色器；应用图标支持按单个快捷方式独立选择**抗锯齿圆形裁切**或**自适应外扩满铺**。
- **1:1 真机壁纸实时预览**：加载系统当前壁纸进行全屏交互预览，所有滑块与开关实时热重载；组件模糊与全屏背景模糊按高斯近似 `sqrt(r_fullscreen² + r_component²)` 叠加，与 SystemUI 真机渲染同源；支持「按住连续滑动」及「松手执行」真机行为测试，共用 `BubbleInteractionHelper` 与 `FolderKeepAliveZone` 确保手感一致。

### 8. 快捷方式启动日志（排错与审计）
- 在「设置 → 快捷方式启动日志」中统一记录来自锁屏面板、应用内预览、编辑页测试、快捷市场测试等全部触发记录。
- 采用独立设备加密（DE）存储，自动循环保留**最近 100 条**记录；卡片点击可查看完整详情（启动类型、触发来源、目标用户、执行时间、完整启动参数、成功/失败状态及详细报错信息）。

### 9. 系统级稳定性守护、安全架构与原生 UI
- **SystemUI 崩溃安全模式（SafetyGuard 守护）**：若模块 Hook 引发 `SystemUI` 在 5 分钟内连续异常崩溃达 2 次，运行期将**即时拆解全部 Hook** 并自动切入安全模式恢复原生指纹面板；支持在设置页查看状态、清空崩溃记录、切换总开关与一键重置。
- **模块化 Hook 与跨版本兼容**：系统反射兼容逻辑集中由 `SystemUiCompat` 管理，Hook 层拆分为生命周期主控、停留锁屏解锁（`UnlockStayScreenHook`）与蓝牙 Toast 拦截（`BleUnlockToastHook`）独立模块。
- **跨进程鉴权、性能优化与隐私收敛**：加固 `SettingsProvider` 跨进程鉴权并统一 `HyperOpenConfig` 多源读取；引入图标字形 LRU 缓存、配置写盘防抖合并、幻影层 DisplayList 复用与 Shell 线程池化，并关闭系统自动云备份（`allowBackup="false"`）防止市场作者密钥与运行态数据外泄。
- **Direct Boot 直接启动支持**：配置与状态数据统一落设备加密（DE）存储，重启未解锁即可完成安全校验与 Hook 挂载，并辅以 `ACTION_USER_UNLOCKED` 补装兜底。
- **原生澎湃风格 UI**：基于 **Miuix Compose** 构建，采用原生 WindowDialog / BottomSheet 与顶底栏实时毛玻璃效果，支持跟随系统 / 浅色 / 深色模式、**Monet 动态取色**与**胶囊悬浮底栏**，并提供「恢复默认参数」二次确认一键重置。

</details>

---

<a id="faq"></a>

## ❓ 常见问题

- **担心 Hook 导致 SystemUI 崩溃或卡锁屏怎么办？**
  内置 **SafetyGuard 安全模式**：若 `SystemUI` 在 5 分钟内连续异常崩溃 2 次，模块会即时拆解全部 Hook 并恢复原生指纹面板，避免卡锁屏或无限重启；可在「设置」页查看状态与一键重置。
- **每次修改配置或快捷方式都需要重启系统界面吗？**
  不需要。仅首次安装或重新启用模块时需要重启一次 SystemUI，日常修改外观参数与快捷方式均实时热生效。
- **机型不支持「柔光玻璃」材质怎么办？**
  使用或导入柔光玻璃配置时，不支持该材质的设备会自动降级为**高斯模糊**并智能补偿模糊半径，无需手动逐项修改。
- **为什么需要网络权限？锁屏界面会联网吗？**
  网络权限仅在你主动打开「配置市场 / 快捷市场」浏览、导入或上传时按需访问；`com.android.systemui` 宿主进程与日常离线使用完全零联网。
- **快捷方式打不开或双开应用跳转异常如何排查？**
  打开「设置 → 快捷方式启动日志」，可查看最近 100 条记录的启动类型、目标用户、完整参数及报错详情，快速定位双开空间、Intent 语法或 Root Shell 问题。
- **「从系统快捷方式添加」如何读取桌面固定与各应用长按入口？**
  在「设置」页重启一次系统界面完成模块挂载后，模块会优先通过 SystemUI 原生 `LauncherApps` 代理免 Root 读取并原生拉起；若尚未重启系统界面或个别系统限制跨桌面读取，将自动切换/补充 Root ABX 解析兜底。

---

<a id="build"></a>

## 🛠️ 构建与测试说明

本项目客户端使用 Gradle (Kotlin DSL) 与 JDK 21 构建，在线市场后端采用纯 ESM Cloudflare Worker（详情请参阅 [market-backend/README.md](market-backend/README.md)）：

```bash
# 构建 Release 安装包
./gradlew :app:assembleRelease

# 运行 Android 客户端 JVM 单元测试
./gradlew :app:testDebugUnitTest

# 运行市场后端校验与内存 SQLite Worker 集成测试
node --test market-backend/test/validator.test.mjs market-backend/test/worker.test.mjs
```

Release 构建产物位于：`app/build/outputs/apk/release/app-release.apk`。

---

## 📄 相关信息

- **包名**：`io.github.qmryqmm.hyperopen`
- **作者**：[青冥日月](https://www.coolapk.com/u/3268816)
- **项目主页**：[qmryqmm/HyperOpen](https://github.com/qmryqmm/HyperOpen)
- **LSPosed 模块仓库**：[Xposed-Modules-Repo/io.github.qmryqmm.hyperopen](https://github.com/Xposed-Modules-Repo/io.github.qmryqmm.hyperopen)
- **问题反馈**：[GitHub Issues](https://github.com/qmryqmm/HyperOpen/issues)
- **市场后端文档**：[market-backend/README.md](market-backend/README.md)
- **UI 框架**：[Miuix KMP](https://github.com/miuix-kotlin-multiplatform/miuix)
