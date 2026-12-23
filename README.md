# TaCZ BCn

[下载 0.7.0](https://github.com/456322/tacz-bcn/releases/tag/v0.7.0) · 1.21.1 NeoForge / 1.20.1 Forge · 仅客户端

装上大枪包后，还没拿出枪，显存就多占了 1 GiB。我们在 Halo 枪包里找到了一个原因。TaCZ 单独加载工作台等方块的贴图，Minecraft 又把它们拼进了方块图集。光是这张图集，连同缩小后的各级贴图就有 1,364 MiB。

TaCZ BCn 让这些独立贴图不再重复进入图集。在同一套客户端上，方块图集缩到了 5.33 MiB。拿枪时用到的贴图也有独立的显存预算。换过一圈枪之后，用不到的贴图会陆续释放。枪包里的 PNG 和模型文件保持原样。

## 安装

按客户端版本选一个文件，和对应的 TaCZ 一起放进 `mods`。升级时移出旧版，再重启游戏。服务器无需安装。

| Minecraft | 加载器 | 下载 | 实测 TaCZ |
| --- | --- | --- | --- |
| 1.21.1 | NeoForge 21.1.x | [NeoForge 版](https://github.com/456322/tacz-bcn/releases/download/v0.7.0/tacz-bcn-neoforge-1.21.1-0.7.0.jar) | [1.2.0-hotfix2](https://modrinth.com/mod/timeless-and-classics-zero/version/ynVt8gti) |
| 1.20.1 | Forge 47.x | [Forge 版](https://github.com/456322/tacz-bcn/releases/download/v0.7.0/tacz-bcn-forge-1.20.1-0.7.0.jar) | 1.1.8-hotfix2、1.2.0-hotfix2 |

### TaCZ Charms 挂件

装了 TaCZ Charms 后，挂件和枪械共用同一份显存预算。Charms 1.1.1 自带 19 张底图，最大 256 × 256，全部保留原色。它们加起来约 1.25 MiB，闲置后可以回收。换上高清挂件包时，模组会按实际模型的 UV 判断是否适合压缩。

挂件包作者可以在 `assets/<命名空间>/tacz_charms/charms/*.json` 中用 `model` 和 `texture` 指定模型与底图。两者可以不同名，也可以来自不同的命名空间。改完资源包按 F3+T 就能刷新对应关系。

**挂件本体也要选对版本。** 1.21.1 需要 NeoForge 版 Charms。Forge 的 `tacz_charms-1.1.1.jar` 可搭配 TaCZ 1.1.8-hotfix2，和 Forge TaCZ 1.2.0-hotfix2 同装时会在挂件自身的 `BedrockPartMixin` 处启动失败。

### 其他模组

NeoForge 21.1.219 实测搭配 [Mesh Loader 0.3.0](https://modrinth.com/mod/tacz-mesh-loader/version/br1MuS1v)、[Iris 1.8.12](https://modrinth.com/mod/iris/version/t3ruzodq) 和 [Sodium 0.6.13](https://modrinth.com/mod/sodium/version/Pb3OXVqC)。光影使用 Complementary Unbound r5.8.1 的 labPBR 模式。

| Forge 1.20.1 实测组合 | 说明 |
| --- | --- |
| [TaCZ 1.1.8-hotfix2](https://modrinth.com/mod/timeless-and-classics-zero/version/AzCBJlex) | 如需 Mesh Loader，搭配 [0.1.8](https://modrinth.com/mod/tacz-mesh-loader/version/PGQI9VTN) |
| [TaCZ 1.2.0-hotfix2](https://modrinth.com/mod/timeless-and-classics-zero/version/AZ6eoM0j) | 如需 Mesh Loader，搭配 [0.3.0](https://modrinth.com/mod/tacz-mesh-loader/version/qUJpc38c) |
| [Accelerated Rendering 1.0.18-alpha](https://www.curseforge.com/minecraft/mc-mods/accelerated-rendering/files/10462363) | 检查 BC7 压缩前后的透明像素，避免加速渲染误判可见面 |
| Oculus 1.8.0、Embeddium 0.3.31 | 用 Complementary Unbound r5.8.1 的 labPBR 模式验证，法线和高光保留原图 |

挂件、快速渲染、Mesh Loader 和光影都可选。快速渲染的实测范围是 Forge 1.20.1。OptiFine 尚未测试。

## 哪些图会被压缩

- **最长边不到 1024 像素**的贴图保留原色。像 AK 的 256 × 256 底图，木护板和金属机匣的颜色就不会因分块压缩混在一起。
- **最长边达到 1024 像素**时，先看模型的每个面在实际贴图上占多少像素。超过 80% 的面各自占用不到 96 个像素，就保留整张底图。Glock 17 的底图虽然有 1024 × 1024 像素，1,569 个面里有 1,458 个小面，占 92.9%。这张图会保留原色。
- 其余符合条件的模型底图和枪械 HUD 优先用 BC7。驱动不支持或压缩结果不满足快速渲染的透明度要求时，依图片类型回退到 BC1、BC3 或原图。法线、高光和自发光贴图不做有损压缩。

无论是否压缩，受管贴图都按需加载。默认预算为 **512 MiB**，可用 `textureBudgetMiB` 调整。预算包括独立模型贴图、挂件、枪械 HUD，以及能识别的 Iris 或 Oculus 配套材质。超出预算时先释放最近没用过的贴图。即使没超预算，闲置 **5 分钟**也会释放。正在绘制的贴图可以暂时超过预算。方块图集、瞄具缓冲、光影场景和其他模组的显存另计。

## 一张贴图能省多少

以正方形底图为例，只算最高分辨率一级。RGBA8 每像素 4 字节，BC7 每 4 × 4 像素块 16 字节。像素风保护和设备支持情况会影响实际使用的格式。

| 尺寸 | RGBA8 | BC7 |
| --- | ---: | ---: |
| 1K × 1K | 4 MiB | 1 MiB |
| 2K × 2K | 16 MiB | 4 MiB |
| 4K × 4K | 64 MiB | 16 MiB |

### 如果贴图一直留在显存里

关掉压缩和流式回收，在 TaCZ 1.2.0-hotfix2 的默认枪包中逐张请求贴图并保持加载。323 张模型底图、71 张 HUD 和 228 张图标共占 **118.79 MiB**。再加载 120 张法线和 210 张高光，合计 **245.68 MiB**。

这是让 952 张贴图同时驻留的实测值。正常游戏只按需加载，实际占用取决于你用过的枪、配件和光影设置。方块图集和驱动开销另计。[查看实测记录](docs/verification.md)

## 切枪和重新加载

从 0.6.0 起，默认在后台解码大图、读取模型 UV 并压缩贴图。大图首次出现时可能短暂显示占位色和低分辨率预览。上传分几帧进行，传完才替换当前贴图。小图继续走原来的直接加载路径。

驱动可能让整个游戏等一次大图编码完成。为缩短这种等待，BC7 编码在单独的 OpenGL 上下文中分段进行。渲染线程每帧默认向上传缓冲写入最多 4 MiB，目标用时 1.5 毫秒。单次驱动调用无法中断，偶尔仍会出现长帧。大图的完整数据也需要时间才能就绪。

## 调整设置

配置文件在 `config/taczbcn-client.toml`。改完按 F3+T 重载资源。更改图集选项后建议重启客户端。

| 设置 | 默认值 | 作用 |
| --- | ---: | --- |
| `enabled` | `true` | 总开关 |
| `textureBudgetMiB` | `512` | 独立贴图预算。设为 0 关闭超预算回收 |
| `textureIdleSeconds` | `300` | 贴图及配套光影材质的闲置秒数。设为 0 关闭超时回收 |
| `asyncUploads` | `true` | 大图后台准备、分帧上传。遇到兼容问题可关闭，恢复同步加载 |
| `uploadMiBPerFrame` | `4` | 每帧分批传输的 MiB 上限。调低可减少每帧工作量，完整贴图出现得更晚 |
| `uploadBudgetMicros` | `1500` | 每帧上传的目标用时，单位为微秒。达到后暂停提交下一块 |
| `hostCacheMiB` | `128` | 系统内存中的压缩数据缓存，设为 0 关闭 |
| `maxEvictionsPerFrame` | `4` | 每帧最多回收的独立贴图数 |
| `pixelArtPercent` | `80` | 小面比例超过这个百分数就保留原图。设为 100 关闭像素风保护 |
| `pixelArtFacePixels` | `96` | UV 面积严格小于此值才计为小面 |
| `preferBC7` | `true` | 优先使用 BC7。首次加载大图时有明显停顿可试着关闭 |
| `compressHud` | `true` | 允许压缩大尺寸 HUD。小字出现色块时可关闭 |
| `minPixels` | `16384` | 额外的宽 × 高下限。调低它不会让短于 1K 的图参与压缩 |
| `trimBlockAtlas` | `true` | 跳过自动收集的重复贴图。其他模组动态读取方块图集出现缺图时可关闭 |
| `scopeIdleSeconds` | `15` | 瞄具缓冲单独计时。设为 0 关闭这项回收 |
| `logTextures` | `false` | 在 `logs/latest.log` 记录压缩、像素风判断、回收和恢复 |

从旧版升级时，`textureIdleSeconds` 取代 `pbrIdleSeconds`，默认按 300 秒计时。开启详细日志后，搜索 `TaCZ BCn` 即可核对上传格式与回收原因。

BC7、BC3、BC1 都有损。后台压缩的结果可以缓存在系统内存中，超出显存预算时无需再从显卡读回。因闲置超时而释放的贴图同时清除缓存。解码、编码和上传时会短暂使用额外内存和显存。

## 构建

在仓库根目录运行 Gradle Wrapper。Linux 和 macOS 把 `.\gradlew.bat` 换成 `./gradlew`。

| 目标 | JDK | 构建命令 | 产物目录 |
| --- | --- | --- | --- |
| 1.21.1 NeoForge | 21 | `.\gradlew.bat -p neoforge build` | `neoforge/build/libs/` |
| 1.20.1 Forge | 17 | `.\gradlew.bat build` | `build/libs/` |

可选的 GPU 检查需要图形桌面和本地 TaCZ 默认枪包。把参数改为你的实际路径。

```powershell
.\gradlew.bat -p neoforge verifyGpu -PtaczAssets="D:/path/to/tacz_default_gun/assets/tacz"
.\gradlew.bat verifyGpu -PtaczAssets="D:/path/to/tacz_default_gun/assets/tacz"
```

## 许可证

本项目的模组代码和文档采用 [MIT 许可证](LICENSE)。[Gradle Wrapper](gradle/wrapper/LICENSE) 沿用 Apache 2.0。Minecraft、TaCZ、枪包、光影和第三方模组的权利归各自作者，仓库不分发这些资源。
