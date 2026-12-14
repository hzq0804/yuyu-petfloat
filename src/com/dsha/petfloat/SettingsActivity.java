package com.dsha.petfloat;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

/** 设置页：背景图、页面透明度、API Key、省电模式、版本 */
public class SettingsActivity extends Activity {

    private static final int REQ_PICK = 2201;

    private static final int C_CARD = 0xFF141C29;
    private static final int C_STROKE = 0xFF243247;
    private static final int C_TEXT = 0xFFE9F1FA;
    private static final int C_SUB = 0xFF8CA0B6;
    private static final int C_ACCENT = 0xFF62C7FF;

    private FrameLayout frame;
    private int appliedAlpha;
    private int pendingWhich = Background.SETTINGS;
    private int appliedVer = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        appliedAlpha = Background.alpha(this);
        appliedVer = Background.version(this);
        build();
    }

    private LinearLayout pageRoot;

    private void requestIgnoreBattery() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                android.os.PowerManager pm =
                        (android.os.PowerManager) getSystemService(android.content.Context.POWER_SERVICE);
                if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                    Toast.makeText(this, "已经是「醒着」状态了，不用再设",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                Intent it = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                it.setData(android.net.Uri.parse("package:" + getPackageName()));
                startActivity(it);
                return;
            }
        } catch (Throwable ignored) { }
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            Toast.makeText(this, "在列表里找到「鱼鱼桌宠」，把它设成不限制", Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            Toast.makeText(this, "这台手机没这个开关，跳过就行", Toast.LENGTH_SHORT).show();
        }
    }

    private void build() {
        frame = new FrameLayout(this);
        Background.applyBackground(this, frame, Background.SETTINGS);

        // 顶部三横线：跟主页同一位置同一颜色，只管这一页的页面浓度
        TextView menu = new TextView(this);
        menu.setText("☰");
        menu.setTextColor(0xFFFFFFFF);
        menu.setTextSize(23f);
        menu.setTypeface(null, android.graphics.Typeface.BOLD);
        menu.setGravity(Gravity.CENTER);
        menu.setClickable(true);
        menu.setAlpha(0.60f);
        menu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AlphaMenu.show(SettingsActivity.this, Background.SETTINGS, false);
            }
        });
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(dp(56), dp(34));
        mlp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        mlp.topMargin = dp(12);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout root = new LinearLayout(this);
        pageRoot = root;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(56), dp(18), dp(30));
        scroll.addView(root, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 顶栏：返回 + 标题
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextColor(C_TEXT);
        back.setTextSize(26f);
        back.setGravity(Gravity.CENTER);
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        head.addView(back, new LinearLayout.LayoutParams(dp(34), dp(34)));

        TextView title = new TextView(this);
        title.setText("设置");
        title.setTextColor(C_TEXT);
        title.setTextSize(21f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(dp(6), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(head);

        // ---------- 背景 ----------
        LinearLayout bgCard = card();
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(14);
        root.addView(bgCard, clp);
        // 折叠头部
        final SharedPreferences sp = getSharedPreferences("petfloat", MODE_PRIVATE);
        boolean bgOpen = sp.getBoolean("bg_section_open", false);   // 记住上次：默认收起
        final LinearLayout bgBody = new LinearLayout(this);
        bgBody.setOrientation(LinearLayout.VERTICAL);
        bgBody.setVisibility(bgOpen ? View.VISIBLE : View.GONE);

        LinearLayout bgHead = new LinearLayout(this);
        bgHead.setOrientation(LinearLayout.HORIZONTAL);
        bgHead.setGravity(Gravity.CENTER_VERTICAL);
        bgHead.setPadding(dp(16), dp(10), dp(14), dp(10));
        bgHead.setClickable(true);

        final TextView bgArrow = new TextView(this);
        bgArrow.setText(bgOpen ? "▾" : "▸");
        bgArrow.setTextColor(C_ACCENT);
        bgArrow.setTextSize(13f);
        bgArrow.setPadding(0, 0, dp(8), 0);
        bgHead.addView(bgArrow);

        TextView bgTitle = new TextView(this);
        bgTitle.setText("背景");
        bgTitle.setTextColor(C_TEXT);
        bgTitle.setTextSize(14.5f);
        bgTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        bgHead.addView(bgTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView bgSub = new TextView(this);
        bgSub.setText("图 + 页面不透明度");
        bgSub.setTextColor(C_SUB);
        bgSub.setTextSize(11f);
        bgHead.addView(bgSub);

        bgHead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = bgBody.getVisibility() != View.VISIBLE;
                bgBody.setVisibility(show ? View.VISIBLE : View.GONE);
                bgArrow.setText(show ? "▾" : "▸");
                getSharedPreferences("petfloat", MODE_PRIVATE).edit()
                        .putBoolean("bg_section_open", show).apply();
            }
        });
        bgCard.addView(bgHead);
        bgCard.addView(bgBody);

        bgBody.addView(row("🏠", "主页面背景",
                Background.hasBg(this, Background.MAIN) ? "已设置，点一下换一张" : "未设置，点一下从相册挑",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pickImage(Background.MAIN);
                    }
                }));
        if (Background.hasBg(this, Background.MAIN)) {
            bgBody.addView(row("✕", "清除主页面背景", "回到默认深蓝渐变", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Background.clearBg(SettingsActivity.this, Background.MAIN);
                    recreate();
                }
            }));
        }

        bgBody.addView(row("⚙", "设置页背景（这一页）",
                Background.hasBg(this, Background.SETTINGS) ? "已设置，点一下换一张" : "未设置，点一下从相册挑",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pickImage(Background.SETTINGS);
                    }
                }));
        if (Background.hasBg(this, Background.SETTINGS)) {
            bgBody.addView(row("✕", "清除设置页背景", "回到默认深蓝渐变", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Background.clearBg(SettingsActivity.this, Background.SETTINGS);
                    recreate();
                }
            }));
        }

        // 开机动画（视频或图片，自己设）
        String sinfo = getSharedPreferences("petfloat", MODE_PRIVATE).getString("splash_info", "");
        String sdesc = Splash.describe(this);
        if (sinfo.length() > 0 && Splash.has(this)) sdesc = sdesc + " · 原始" + sinfo;
        bgBody.addView(row("🎬", "开机动画", sdesc,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pickSplash();
                    }
                }));
        if (Splash.has(this)) {
            bgBody.addView(row("▶", "预览开机动画", "先看效果，不满意再换", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i = new Intent(SettingsActivity.this, SplashActivity.class);
                    i.putExtra("preview", true);
                    startActivity(i);
                }
            }));
            bgBody.addView(row("✕", "去掉开机动画", "打开就直进主界面", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Splash.clear(SettingsActivity.this);
                    recreate();
                }
            }));
        }

        // 5.113：「你和鱼鱼」「API Key」搬去私语间的 ⋯ 菜单了，这里不再重复

        // ---------- 坚果云备份 ----------
        LinearLayout nutCard = card();
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(12);
        root.addView(nutCard, nlp);
        LinearLayout nutBody = addCollapsible(nutCard, "☁ 坚果云备份", "账号 / 备份 / 恢复", "nut_section_open", false);

        nutBody.addView(row("👤", "坚果云账号",
                Nutstore.ready(this) ? Nutstore.email(this) : "未填写（填一次就行）",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showNutDialog();
                    }
                }));

        nutBody.addView(row("⚙", "自动备份", Nutstore.flagsSummary(this),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showNutModeDialog();
                    }
                }));

        nutBody.addView(row("↑", "立即备份", Nutstore.lastBackup(this).length() > 0
                        ? "上次：" + Nutstore.lastBackup(SettingsActivity.this)
                        : "把设置、背景、快捷应用存到网盘",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (!Nutstore.ready(SettingsActivity.this)) {
                            showNutDialog();
                            return;
                        }
                        Toast.makeText(SettingsActivity.this, "正在备份…", Toast.LENGTH_SHORT).show();
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final String msg = Nutstore.backup(SettingsActivity.this);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        Toast.makeText(SettingsActivity.this, msg, Toast.LENGTH_LONG).show();
                                        recreate();
                                    }
                                });
                            }
                        }).start();
                    }
                }));

        nutBody.addView(row("↓", "从坚果云恢复", "换手机 / 重装后拉回来",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (!Nutstore.ready(SettingsActivity.this)) {
                            showNutDialog();
                            return;
                        }
                        Toast.makeText(SettingsActivity.this, "正在恢复…", Toast.LENGTH_SHORT).show();
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final String msg = Nutstore.restore(SettingsActivity.this);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        Toast.makeText(SettingsActivity.this, msg, Toast.LENGTH_LONG).show();
                                        recreate();
                                    }
                                });
                            }
                        }).start();
                    }
                }));

        // 版本放在最下面
        LinearLayout verCard = card();
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(12);
        root.addView(verCard, vlp);
        verCard.addView(row("v", "版本 " + versionName(), "鱼鱼桌宠", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Toast.makeText(SettingsActivity.this, "版本 " + versionName(), Toast.LENGTH_SHORT).show();
            }
        }));

        // 设置页也跟着同一个透明度走（最低 4%），只有「页面不透明度」这块和顶栏保底 30%
        float ca = Background.contentAlpha(this);
        bgCard.setAlpha(ca);
        nutCard.setAlpha(ca);
        verCard.setAlpha(ca);
        head.setAlpha(Math.max(0.30f, ca));

        frame.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        frame.addView(menu, mlp);   // 最后加，压在最上层才点得到
        setContentView(frame);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从相册回来 / 别的页面改了透明度，重画一次
        if (Background.alpha(this) != appliedAlpha || Background.version(this) != appliedVer) {
            appliedAlpha = Background.alpha(this);
            appliedVer = Background.version(this);
            recreate();
        }
    }

    private void pickImage(int which) {
        pendingWhich = which;
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, REQ_PICK);
        } catch (Throwable e) {
            Toast.makeText(this, "系统没有可用的相册选择器", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri == null) return;
            boolean ok = Background.saveBg(this, uri, pendingWhich);
            Toast.makeText(this, ok ? "背景换好了" : "这张图读不出来，换一张试试",
                    Toast.LENGTH_SHORT).show();
            if (ok) recreate();
        }
        if (requestCode == REQ_SPLASH && resultCode == RESULT_OK && data != null) {
            Uri uri2 = data.getData();
            if (uri2 == null) return;
            String mime = null;
            try {
                mime = getContentResolver().getType(uri2);
            } catch (Throwable ignored) {
            }
            boolean ok2 = Splash.save(this, uri2, mime);
            Toast.makeText(this, ok2 ? "开机动画换好了" : "这个文件读不出来，换一个视频或图片试试",
                    Toast.LENGTH_SHORT).show();
            if (ok2) recreate();
        }
    }

    private static final int REQ_SPLASH = 9021;

    private void pickSplash() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "image/*"});
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, REQ_SPLASH);
        } catch (Throwable e) {
            Toast.makeText(this, "系统没有可用的文件选择器", Toast.LENGTH_SHORT).show();
        }
    }

    private void showNutModeDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), 0);

        final CheckBox c1 = check("自动备份：每次打开 App 有改动就上传", Nutstore.autoBackup(this));
        final CheckBox c2 = check("自动恢复：云端比本地新就自动拉下来", Nutstore.autoRestore(this));
        final CheckBox c3 = check("只传变化的内容（省流量，推荐）", Nutstore.onlyChanged(this));
        final CheckBox c4 = check("备份里包含背景图（两张图，约 1~2MB）", Nutstore.includeBg(this));
        box.addView(c1);
        box.addView(c2);
        box.addView(c3);
        box.addView(c4);

        TextView hint = new TextView(this);
        hint.setTextSize(11.5f);
        hint.setTextColor(0xFF9AA6B8);
        hint.setPadding(0, dp(10), 0, 0);
        hint.setText("备份内容是设置 + 快捷应用 + 背景图，存成一个文件放网盘根目录，每次整份覆盖，所以不会有旧文件堆积。");
        box.addView(hint);

        new AlertDialog.Builder(this)
                .setTitle("坚果云自动备份")
                .setView(box)
                .setPositiveButton("保存并上传", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        Nutstore.setFlags(SettingsActivity.this, c1.isChecked(), c2.isChecked(),
                                c3.isChecked(), c4.isChecked());
                        if (!Nutstore.ready(SettingsActivity.this)) {
                            showNutDialog();
                            return;
                        }
                        Toast.makeText(SettingsActivity.this, "正在备份…", Toast.LENGTH_SHORT).show();
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final String msg = Nutstore.backup(SettingsActivity.this);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        Toast.makeText(SettingsActivity.this, msg, Toast.LENGTH_LONG).show();
                                        recreate();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("关闭", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        Nutstore.setFlags(SettingsActivity.this, c1.isChecked(), c2.isChecked(),
                                c3.isChecked(), c4.isChecked());
                        recreate();
                    }
                })
                .show();
    }

    private CheckBox check(String text, boolean on) {
        CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setTextSize(13f);
        cb.setChecked(on);
        cb.setPadding(0, dp(6), 0, dp(6));
        return cb;
    }

    private void showNutDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);

        final EditText mail = new EditText(this);
        mail.setSingleLine(true);
        mail.setTextSize(13f);
        mail.setHint("坚果云登录邮箱");
        mail.setInputType(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        mail.setText(Nutstore.email(this));
        box.addView(mail);

        final EditText pwd = new EditText(this);
        pwd.setSingleLine(true);
        pwd.setTextSize(13f);
        pwd.setHint("应用密码（不是登录密码）");
        pwd.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pwd.setText(Nutstore.pass(this));
        box.addView(pwd);

        new AlertDialog.Builder(this)
                .setTitle("坚果云账号")
                .setMessage("网页版坚果云 → 账户信息 → 安全选项 → 添加应用 → 生成「应用密码」，把那一串填在下面。")
                .setView(box)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        Nutstore.save(SettingsActivity.this,
                                mail.getText() == null ? "" : mail.getText().toString(),
                                pwd.getText() == null ? "" : pwd.getText().toString());
                        Toast.makeText(SettingsActivity.this,
                                Nutstore.ready(SettingsActivity.this) ? "账号存好了" : "账号不完整",
                                Toast.LENGTH_SHORT).show();
                        recreate();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showBondDialog() {
        // 一条里前后两段：左边称呼，右边关系
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setPadding(dp(18), dp(12), dp(10), dp(4));

        final EditText nameIn = new EditText(this);
        nameIn.setSingleLine(true);
        nameIn.setTextSize(13f);
        nameIn.setHint("称呼：阿泽");
        nameIn.setText(Bond.name(this));
        nameIn.setPadding(dp(10), dp(8), dp(10), dp(8));

        final EditText relIn = new EditText(this);
        relIn.setSingleLine(true);
        relIn.setTextSize(13f);
        relIn.setHint("关系：男朋友");
        relIn.setText(Bond.rel(this));
        relIn.setPadding(dp(10), dp(8), dp(10), dp(8));

        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        l1.rightMargin = dp(8);
        box.addView(nameIn, l1);
        box.addView(relIn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        new AlertDialog.Builder(this)
                .setTitle("你和鱼鱼")
                .setMessage("左边写鱼鱼怎么叫你，右边写你对鱼鱼是谁；两段会直接拼在一起，例如「阿泽男朋友，你回来啦。」")
                .setView(box)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        Bond.saveName(SettingsActivity.this,
                                nameIn.getText() == null ? "" : nameIn.getText().toString());
                        Bond.saveRel(SettingsActivity.this,
                                relIn.getText() == null ? "" : relIn.getText().toString());
                        Toast.makeText(SettingsActivity.this,
                                Bond.call(SettingsActivity.this).length() > 0 ? "好了，鱼鱼以后就这么叫你" : "已清空",
                                Toast.LENGTH_SHORT).show();
                        recreate();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showKeyDialog() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(13f);
        input.setHint("sk-...");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        input.setText(DeepSeekBalance.getKey(this));
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        new AlertDialog.Builder(this)
                .setTitle("DeepSeek API Key")
                .setMessage("在 DeepSeek 开放平台「API keys」复制 sk- 开头那串。只存在本机。")
                .setView(input)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String k = input.getText() == null ? "" : input.getText().toString().trim();
                        DeepSeekBalance.saveKey(SettingsActivity.this, k);
                        Toast.makeText(SettingsActivity.this,
                                k.length() > 8 ? "Key 存好了，长按鱼鱼可以查余额" : "Key 清空了",
                                Toast.LENGTH_SHORT).show();
                        recreate();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /* ---------- 小工具 ---------- */

    /** 生成可折叠分组的头部，返回内容区（往里加 row 就行），行为跟「背景」一致 */
    private LinearLayout addCollapsible(LinearLayout cardView, String titleText, String subText,
                                        String prefKey, boolean defaultOpen) {
        final boolean open = getSharedPreferences("petfloat", MODE_PRIVATE).getBoolean(prefKey, defaultOpen);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(open ? View.VISIBLE : View.GONE);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(10), dp(14), dp(10));
        head.setClickable(true);

        final TextView arrow = new TextView(this);
        arrow.setText(open ? "▾" : "▸");
        arrow.setTextColor(C_ACCENT);
        arrow.setTextSize(13f);
        arrow.setPadding(0, 0, dp(8), 0);
        head.addView(arrow);

        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextColor(C_TEXT);
        title.setTextSize(14.5f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (subText != null) {
            TextView sub = new TextView(this);
            sub.setText(subText);
            sub.setTextColor(C_SUB);
            sub.setTextSize(11f);
            head.addView(sub);
        }

        head.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = body.getVisibility() != View.VISIBLE;
                body.setVisibility(show ? View.VISIBLE : View.GONE);
                arrow.setText(show ? "▾" : "▸");
                getSharedPreferences("petfloat", MODE_PRIVATE).edit()
                        .putBoolean(prefKey, show).apply();
            }
        });
        cardView.addView(head);
        cardView.addView(body);
        return body;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Background.cardColor(this));
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), C_STROKE);
        c.setBackground(bg);
        c.setPadding(0, dp(10), 0, dp(10));
        return c;
    }

    private TextView sectionTitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(C_TEXT);
        t.setTextSize(14.5f);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(dp(16), dp(4), dp(16), dp(8));
        return t;
    }

    private View row(String mark, String title, String sub, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(11), dp(14), dp(11));
        GradientDrawable rb = new GradientDrawable();
        rb.setColor(0x33101824);
        rb.setCornerRadius(dp(12));
        row.setBackground(rb);
        row.setClickable(true);
        row.setOnClickListener(click);

        TextView m = new TextView(this);
        m.setText(mark);
        m.setTextColor(C_ACCENT);
        m.setTextSize(13f);
        m.setGravity(Gravity.CENTER);
        m.setWidth(dp(30));
        row.addView(m);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(C_TEXT);
        t.setTextSize(13.5f);
        texts.addView(t);
        if (sub != null) {
            TextView s = new TextView(this);
            s.setText(sub);
            s.setTextColor(C_SUB);
            s.setTextSize(11f);
            s.setPadding(0, dp(2), 0, 0);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView chev = new TextView(this);
        chev.setText("›");
        chev.setTextColor(0xFF4C6379);
        chev.setTextSize(16f);
        row.addView(chev);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(8), dp(4), dp(8), 0);
        LinearLayout wrap = new LinearLayout(this);
        wrap.addView(row, lp);
        return wrap;
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PetOverlayService.PREFS, MODE_PRIVATE);
    }

    private String versionName() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName;
        } catch (Throwable e) {
            return "-";
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
