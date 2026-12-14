# 鱼鱼桌宠（Android）

一个悬浮在自己桌面上的「鱼鱼」桌宠 App：悬浮立绘 + 聊天 + 记忆。

## 这个仓库里有什么

- `src/` 全部 Java 源码（悬浮窗、聊天、通道、记忆、工作台）
- `res/` 布局、图标、字符串
- `assets/` 立绘与背景素材（**大素材不在这里**，见下）
- `libs/xz-1.9.jar` 解压引擎 rootfs 用
- `AndroidManifest*.xml`、`build.gradle`、`settings.gradle`、`build-local.sh` 构建脚本

## 不在这里的东西（体积原因）

GitHub 单文件上限 100MB，仓库也不适合塞几百 MB 的东西，所以下面这些只留在本地：

| 路径 | 体积 | 说明 |
| --- | --- | --- |
| `assets/runtime/rootfs-arm64-v8a.tar.xz` | 149MB | DSH 引擎的 rootfs，单个文件超 GitHub 上限 |
| `assets/anim/` | 131MB | 逐帧动画素材 |
| `out/`、`out-public/` | 每个 APK 339MB | 打包产物，不进仓库 |
| `pet.keystore` | — | 签名密钥，**绝对不要提交** |

要完整打包，本地补回上述目录即可（`build-local.sh` 打出 `out/petfloat.apk`）。

## 构建

```bash
# 需要 JDK 8 + Android SDK（android-34 build-tools）
rm -rf classes && mkdir -p classes
javac -encoding UTF-8 -source 8 -target 8 \
  -classpath "$ANDROID_HOME/platforms/android-34/android.jar:libs/xz-1.9.jar" \
  -d classes $(find src -name '*.java')
sh build-local.sh     # 产出 out/petfloat.apk
```

## 主要功能

- 悬浮桌宠：立绘、表情、摸头、拖动、点击穿透
- 聊天：直接走通道（OpenAI 兼容 `/chat/completions`），多通道轮换与自检
- 记忆：本地 JSON 记忆库（事实槽位 + 事件），可导出/导入
- 电脑记忆库：局域网内把记忆同步到电脑 D 盘（配套 `fishmem` 小服务，见 README 的同步说明）
- 引擎通道：可选（默认关闭），开启后走本机 DSH 引擎与其插件

## 版本

当前源码对应 `5.163 / versionCode 377`。
