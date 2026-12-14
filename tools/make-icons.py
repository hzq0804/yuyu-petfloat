#!/usr/bin/env python3
"""Regenerate res/mipmap-*/ic_launcher*.png from one square source photo."""
import os
import sys
from PIL import Image

SRC = sys.argv[1] if len(sys.argv) > 1 else "icon-source.png"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

LEGACY = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
ADAPTIVE = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}

src = Image.open(SRC).convert("RGBA")
if src.width != src.height:
    side = min(src.width, src.height)
    left = (src.width - side) // 2
    top = (src.height - side) // 2
    src = src.crop((left, top, left + side, top + side))

for density, size in LEGACY.items():
    out_dir = os.path.join(ROOT, "res", "mipmap-" + density)
    os.makedirs(out_dir, exist_ok=True)
    src.resize((size, size), Image.LANCZOS).save(os.path.join(out_dir, "ic_launcher.png"))

for density, size in ADAPTIVE.items():
    out_dir = os.path.join(ROOT, "res", "mipmap-" + density)
    os.makedirs(out_dir, exist_ok=True)
    src.resize((size, size), Image.LANCZOS).save(
        os.path.join(out_dir, "ic_launcher_foreground.png"))

print("icons regenerated from", SRC)


==============================================================================
二进制文件清单（需从原工程目录取得）
==============================================================================

assets/idle1.webm                      427005 B   待机动画：东张西望（来自 dsh-pet）
assets/idle2.webm                      433769 B   待机动画：原地小憩沉眠
assets/act_fish.webm                   459590 B   点击动作：吃白饭
assets/act_dance.webm                  578915 B   点击动作：优雅女仆舞
assets/act_scare.webm                  282771 B   点击动作：被吓一跳
assets/act_think.webm                  326752 B   点击动作：碎碎念-发呆碎碎念
assets/character.png                  1175558 B   省电模式的静态立绘
pet.keystore                             2610 B   签名用 keystore（勿公开）

res/mipmap-mdpi/ic_launcher.png          5976 B   旧系统方形图标 48px
res/mipmap-hdpi/ic_launcher.png         12172 B   旧系统方形图标 72px
res/mipmap-xhdpi/ic_launcher.png        20180 B   旧系统方形图标 96px
res/mipmap-xxhdpi/ic_launcher.png       41054 B   旧系统方形图标 144px
res/mipmap-xxxhdpi/ic_launcher.png      67191 B   旧系统方形图标 192px
res/mipmap-mdpi/ic_launcher_foreground.png      24823 B   自适应图标前景 108px
res/mipmap-hdpi/ic_launcher_foreground.png      50237 B   自适应图标前景 162px
res/mipmap-xhdpi/ic_launcher_foreground.png      81795 B   自适应图标前景 216px
res/mipmap-xxhdpi/ic_launcher_foreground.png     160656 B   自适应图标前景 324px
res/mipmap-xxxhdpi/ic_launcher_foreground.png     257908 B   自适应图标前景 432px

==============================================================================
构建方式
==============================================================================

A) 容器 / 手机上（本工程实际使用的构建）：
   $ sh build.sh
   -> out/petfloat.apk
   依赖: openjdk-17-jdk-headless aapt2 apksigner zipalign dalvik-exchange python3
   SDK 路径默认 /usr/lib/android-sdk（可用 ANDROID_SDK 覆盖）

B) Android Studio：
   直接打开本目录，AGP 8.5.2 / compileSdk 34 / JDK 17，
   执行 assembleDebug 或 assembleRelease（签名换成你自己的 keystore）。

C) 图标重做：
   $ python3 tools/make-icons.py 你的方图.png
   会重新生成 res/mipmap-*/ 下的 10 张 PNG。

==============================================================================
运行时要点（源码里已实现）
==============================================================================

* 悬浮窗两条载体：普通前台服务(TYPE_APPLICATION_OVERLAY 2038)
  与无障碍服务(TYPE_ACCESSIBILITY_OVERLAY 2032)，同一时刻只允许一个窗口。
* 拖动/点击手势由 DraggableWebView 拦截，不依赖网页滚动。
* 息屏暂停视频；省电模式(eco=1)显示静态图，点击才播动画。
* 开机广播 / 应用更新后按 SharedPreferences 里的 wanted 标记恢复。
* 通知常驻，带「收起鱼」动作；点通知回到设置页。

素材许可：动画与角色图来自 dsh-pet 包，其声明为代码 MIT、素材禁止商用。
==============================================================================
