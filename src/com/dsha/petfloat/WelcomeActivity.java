package com.dsha.petfloat;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.VideoView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Random;

/** 鱼鱼互动页：深色底 + 会呼吸会眨眼的大立绘 + 气泡 + 底部三键 */
public class WelcomeActivity extends Activity {

    private static final String PREF = "petfloat";
    private static final String KEY_LIKE = "like_count";

    private static final String[] LINES = {
            "你、你今天来得好晚……我一直盯着门口的。",
            "我刚刚在窗边等你，等到有点困了。",
            "那个……你今天身上有股好闻的味道。",
            "别、别一直看着我，我会不知道说什么。",
            "我是不是有点奇怪？你一说话我就紧张。",
            "刚才尾巴不听话，明明想藏起来的，还是被你看见了。",
            "你要是忙就先忙，我在这儿待着，不会走的。",
            "今天的水有点凉……不过你来了就不凉了。",
            "我、我没有在想你，只是刚好在这儿。",
            "你笑什么呀……我脸上沾到什么了吗？",
            "如果明天你也来，我就……提前把灯打开。",
            "能不能，再多陪我一下下？就一下下。"
    };

    private final Random rnd = new Random();
    private final Handler ui = new Handler();
    private TextView bubble;
    private HeroView pet;
    private Bitmap idleBmp, blinkBmp, bareBmp, sailorBmp, sailorBareBmp, pleasedBmp, pinchedBmp;
    private Runnable hideBubble;
    private VideoView sea;
    private boolean seaReady = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);

        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF080C18, 0xFF1C2946, 0xFF0A0F1C}));
        setContentView(root);

        // ---------- 动态海底背景（写实深海，无鲸鱼） ----------
        addSeaBackground(root);

        // ---------- 立绘 ----------
        idleBmp = loadAsset("hero_idle.png");
        blinkBmp = loadAsset("hero_blink.png");
        bareBmp = loadAsset("hero_bare.png");
        sailorBmp = loadAsset("hero_sailor.png");
        sailorBareBmp = loadAsset("hero_sailor_bare.png");
        pleasedBmp = loadAsset("hero_pleased.png");
        pinchedBmp = loadAsset("hero_pinched.png");

        pet = new HeroView(this);
        Bitmap faceMaskBmp = loadAsset("hero_facemask.png");
        if (faceMaskBmp != null) pet.setFaceMask(faceMaskBmp);
        pet.setBitmaps(idleBmp, blinkBmp, bareBmp, sailorBmp, sailorBareBmp, pleasedBmp, pinchedBmp);
        // 尾巴独立一层：底背层 + 可直接绕枢轴摆动的尾巴
        Bitmap tailPart = loadAsset("hero_tail.png");
        Bitmap tailErase = loadAsset("hero_tail_erase.png");
        if (tailPart != null && tailErase != null) {
            pet.setTail(tailPart, tailErase, 0.628f, 0.581f, 1.0f, 0.807f, 0.821f, 0.769f);
        }
        pet.setListener(new HeroView.Listener() {
            @Override
            public void onPeel(int stage) {
                say(pickNoRepeat(PEEL_LINES));
                pet.squint(320);
            }

            @Override
            public void onWear(int stage) {
                say(pickNoRepeat(WEAR_LINES));
                pet.squint(320);
            }

            @Override
            public void onPet(int zone) {
                say(pickZone(zone));
                // 除了私处，所有部位都是「摸脸同款」反应：脸颊挤压 + 脸红
                if (zone == HeroView.ZONE_PRIVATE) {
                    pet.squint(900);
                } else {
                    pet.pinchNow(zone == HeroView.ZONE_HEAD ? 1100 : 850);
                }
                if (zone == HeroView.ZONE_TAIL) pet.flickTail(7.5f);
            }

            @Override
            public void onHint(String text) {
                say(text);
            }

            @Override
            public void onOutfit(boolean sailor) {
                say(sailor ? "换这件？……领口有点松，你别看太仔细。" : "换回来了，还是这身习惯一点。");
            }

            @Override
            public void onTap() {
                tap();
            }
        });
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        plp.topMargin = dp(0);
        plp.bottomMargin = dp(4);
        root.addView(pet, plp);

        pet.post(new Runnable() {
            @Override
            public void run() {
                pet.setPivotY(pet.getHeight());
                pet.setPivotX(pet.getWidth() / 2f);
                pet.setRunning(true);
            }
        });

        pet.setOnTouchListener(new TouchListener());

        // ---------- 气泡 ----------
        bubble = new TextView(this);
        bubble.setTextSize(13.5f);
        bubble.setTextColor(0xFFFFFFFF);
        bubble.setLineSpacing(dp(3), 1f);
        bubble.setGravity(Gravity.CENTER);
        bubble.setPadding(dp(16), dp(11), dp(16), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE83B2A55);
        bg.setCornerRadius(dp(14));
        bubble.setBackground(bg);
        bubble.setAlpha(0f);
        bubble.setClickable(true);
        bubble.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                say(pick());
            }
        });
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        blp.topMargin = dp(10);
        root.addView(bubble, blp);

        // 底部条已去掉：只保留整只立绘，别的东西都不挡人。
        // ---------- 右下角小圆钮 ----------
        TextView star = new TextView(this);
        star.setText("✦");
        star.setTextSize(17f);
        star.setTextColor(0xFFDCE6FF);
        star.setGravity(Gravity.CENTER);
        GradientDrawable starBg = new GradientDrawable();
        starBg.setShape(GradientDrawable.OVAL);
        starBg.setColor(0x99152240);
        starBg.setStroke(dp(1), 0x66C7D6FF);
        star.setBackground(starBg);
        star.setClickable(true);
        star.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMain();
            }
        });
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(dp(42), dp(42));
        slp.gravity = Gravity.RIGHT | Gravity.BOTTOM;
        slp.rightMargin = dp(16);
        slp.bottomMargin = dp(18);
        root.addView(star, slp);

        // 5.109：左下角加一个原生 DeepSeekHarness 的黑色入口（跟上面鲸鱼同一个去处）
        android.widget.ImageView dshBtn = new android.widget.ImageView(this);
        try {
            java.io.InputStream di = getAssets().open("dsh_icon.png");
            dshBtn.setImageBitmap(android.graphics.BitmapFactory.decodeStream(di));
            di.close();
        } catch (Throwable ignored) {}
        dshBtn.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        dshBtn.setPadding(dp(9), dp(9), dp(9), dp(9));
        // 5.110：黑鲸鱼要压在白底上才认得出，跟图标原样一致
        GradientDrawable dshBg = new GradientDrawable();
        dshBg.setShape(GradientDrawable.OVAL);
        dshBg.setColor(0xF2FFFFFF);
        dshBg.setStroke(dp(1), 0x33223041);
        dshBtn.setBackground(dshBg);
        dshBtn.setElevation(dp(3));
        dshBtn.setClickable(true);
        dshBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new android.content.Intent(WelcomeActivity.this, HarnessWebActivity.class));
                } catch (Throwable t) {
                    android.widget.Toast.makeText(WelcomeActivity.this, "原生入口打不开：" + t.getClass().getSimpleName(),
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            }
        });
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(46), dp(46));
        dlp.gravity = Gravity.LEFT | Gravity.BOTTOM;
        dlp.leftMargin = dp(16);
        dlp.bottomMargin = dp(18);
        root.addView(dshBtn, dlp);

        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                say(Bond.greeting(WelcomeActivity.this));
            }
        }, 600);

        // 5.25：引擎自动唤醒的状态提示（不挡立绘，只在底部一行小字）
        addWakeLine(root);
    }

    /** 不能整只拖着走了：点它、按它、从上往下抹腿，各有各的反应 */
    private class TouchListener implements View.OnTouchListener {
        private float sx, sy;
        private boolean moved;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    moved = false;
                    sx = e.getX();
                    sy = e.getY();
                    pet.touchDown(sx, sy);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(e.getX() - sx) + Math.abs(e.getY() - sy) > dp(9)) moved = true;
                    pet.touchMove(e.getX(), e.getY());
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    pet.touchUp(moved);
                    return true;
            }
            return false;
        }
    }

    /** 点一下：只给表情和台词，不乱跳 */
    private void tap() {
        say(pick());
        pet.squint(420);
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
    }

    private FrameLayout barCell(final int type, View.OnClickListener l) {
        FrameLayout box = new FrameLayout(this);
        IconView ic = new IconView(this, type);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(26), dp(26));
        p.gravity = Gravity.CENTER;
        box.addView(ic, p);
        box.setClickable(true);
        box.setFocusable(true);
        box.setOnClickListener(l);
        box.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                float t = e.getAction() == MotionEvent.ACTION_DOWN ? 1.12f : 1f;
                v.animate().scaleX(t).scaleY(t).setDuration(100).start();
                return false;
            }
        });
        return box;
    }

    private FrameLayout gearCell() {
        FrameLayout box = new FrameLayout(this);
        TextView g = new TextView(this);
        g.setText("⚙");
        g.setTextSize(21f);
        g.setTextColor(0xFFC3CFE8);
        g.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(32), dp(32));
        p.gravity = Gravity.CENTER;
        box.addView(g, p);
        box.setClickable(true);
        box.setFocusable(true);
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(WelcomeActivity.this, SettingsActivity.class));
                overridePendingTransition(0, 0);
            }
        });
        return box;
    }

    private void like() {
        int n = getSharedPreferences(PREF, MODE_PRIVATE).getInt(KEY_LIKE, 0) + 1;
        getSharedPreferences(PREF, MODE_PRIVATE).edit().putInt(KEY_LIKE, n).apply();
        say(n < 5 ? "谢谢……我很喜欢。" : (n < 20 ? "你还记得来找我呀。" : "已经习惯被你摸头了。"));
        pet.blinkNow();
    }

    private static final String[] HEAD_LINES = {
            "别、别摸头啦……头发会被你弄乱的。",
            "唔……你的手好暖，我会想睡的。",
            "摸这么轻……是在哄小孩吗？",
            "再摸一下，我就当没听见。",
            "头、头发是真的会乱，你别怪我。",
            "唔……被摸头的时候，尾巴也不听话了。",
            "你手一放上来，我都不敢抬眼睛看你。",
            "是不是很满意呀，摸得这么顺手。",
            "摸头就摸头，别顺带揉我的耳朵。",
            "我头顶那里是不是很痒……你别笑。",
            "这样被摸着，好像什么烦恼都不见了。",
            "你手再待久一点，我就要靠过去了。",
            "别在我头上画圈圈呀，怪不好意思的。",
            "明明说好不许当小孩哄的……唔。",
            "发饰要掉了，你轻一点啦。",
            "你摸得这么温柔，我会当真的哦。",
            "会被摸傻的……你看我都不说话了。",
            "唔……再摸一下，就一下下。",
            "我头发是不是有点乱？都怪你。",
            "你手上有风的味道……很好闻。",
            "被你摸头，我就想撒娇了，怎么办。",
            "不许一边摸一边笑我，太丢脸了。",
            "我头上有几根翘起来的，你别碰。",
            "这样摸，我会一直等着你的手。",
            "别停呀……手一拿开我还有点空。",
            "你都不问我愿不愿意，就先摸了。",
            "唔……眼皮都开始打架了，都是你害的。",
            "摸完要帮我把头发理顺哦。",
            "我可没有很喜欢……只是没拒绝而已。",
            "头借你摸一会儿，别弄乱我的发饰。",
    };

    private static final String[] BODY_LINES = {
            "呀……！别、别突然碰人家的腰。",
            "那里痒……你、你先别动。",
            "我、我站好了，你别乱摸。"
    };

    private static final String[] LEG_LINES = {
            "腿、腿上不行啦，你手拿开……",
            "别摸我腿呀，人家会站不稳的。",
            "大腿那里很敏感的，你、你别碰。",
            "唔……你手再往上一点就不行了，真的。",
            "喂，摸腿可不是牵手这么简单哦。",
            "我腿都在抖了，你看你干的好事。",
            "别顺着往上摸……我、我要生气了。",
            "裙子下面不许碰！被你摸到我会喊的。",
            "腿有点凉……你的手别乱走就好。",
            "手放在膝盖那里还算可以……再往上就不行。",
            "唔……被你这么摸，腿软得站不住。",
            "别笑我腿抖呀，还不是因为你。",
            "人家腿上的肉很软，你、你轻一点。",
            "你再摸上来，我就夹住你的手了。",
            "腿借你靠一会儿可以，别乱动。",
            "那里是哪里呀……你、你别越过界。",
            "腿上的丝袜被你摸皱了，讨厌。",
            "别一边摸一边低着头看，太不好意思了。",
            "摸腿就摸腿，别往上走呀。",
            "唔……要是被人看见怎么办。",
            "你的手好烫，隔着袜子都感觉得到。",
            "这样摸下去，我要坐不住了。",
            "大腿外侧可以……里面不行，真的不行。",
            "你再往上的话，我就要躲开了哦。",
            "求你了，别在那里停着不动……",
            "你手放下来一点，我才敢呼吸。",
            "腿不是用来玩的啦……唔，好吧，就一会儿。",
            "再摸我就咬你了哦……只是说说。",
            "腿有一点点酸，你帮我揉揉就好，别乱来。",
            "腿借你一会儿……只到膝盖为止。",
    };

    private static final String[] FOOT_LINES = {
            "你怎么摸人家的脚呀……你、你这样好色哦。",
            "脚、脚很敏感的，别碰那里……",
            "喂！摸脚做什么，你、你真是的……",
            "再摸脚我就要生气了……真的会生气的。",
            "脚趾都缩起来了啦，你看你干的好事。",
            "别挠脚心！我、我会踢你的哦。",
            "那里凉凉的……你的手好暖。",
            "你怎么会想到摸脚的呀，真是的……",
            "我脚上没有沾到水吧？别、别嫌弃。",
            "唔……脚踝那里，轻一点。",
            "被你握着脚，我都不好意思动了。",
            "我脚趾不听话，自己蜷起来了……别笑。",
            "你、你是不是很喜欢人家的脚呀……太害羞了。",
            "不许把脚抬起来看！放、放下啦。",
            "脚背也要亲吗……啊不是，我不是那个意思。",
            "你摸的时候我腿都软了，站不住的。",
            "别从脚底往上摸呀，人家会想躲。",
            "我脚有点凉，你要不要帮我捂一会儿？",
            "这样抱着我的脚，好像有点太亲密了……",
            "你手停在那里不动，我更不好意思了。",
            "以后洗脚的时候……你要不要来。啊、不是！",
            "我脚一缩你就笑，坏心眼。",
            "你刚才那下太突然了，我差点踢到你。",
            "唔……脚心被你按着，整个人都酥掉了。",
            "脚趾被你一根根碰过去，太犯规了啦。",
            "别在脚上画圈写字呀，痒得受不了。",
            "说好的只摸一下，你怎么摸这么久。",
            "我脚上还有袜子的印子……不要看。",
            "下次要不要一起泡脚？我、我只是随口说说。",
            "脚借你玩一会儿……但只许一会儿。",
    };

    private static final String[] FACE_LINES = {
            "别、别捏我的脸啦……会被捏变形的。",
            "呀！你手怎么这么软……脸都要被你揉红了。",
            "唔……轻一点，我脸皮很薄的。",
            "喂，捏够了没有呀……我、我又不是包子。",
            "再捏下去，我的脸就要跟你走了。",
            "你这人……怎么老爱捏我脸，好害羞的。",
            "手别捂我眼睛呀，我看不见你了。",
            "别摸我耳朵后面……那里最受不了。",
            "头发别弄乱啦，等一下还要见人的。",
            "你手放在我脸颊上，我都不敢说话了。",
            "别、别靠这么近，脸会烧起来的。",
            "我的脸是不是很红？不要指出来啦。",
            "唔……被你这样捧着，好像要融化了。",
            "捏一下就好了哦，不许捏第二下。",
            "别戳我的酒窝，那是天生的。",
            "你手掌上有味道……很好闻，讨厌。",
            "摸脸就摸脸，别顺带刮我鼻子。",
            "眼睛也要摸吗？我、我会闭上的。",
            "你手指凉凉的，贴在脸上好舒服……才不是。",
            "别笑我脸红，还不是你害的。",
            "这样托着我的下巴，太像偶像剧了啦。",
            "我脸上还有睡痕呢，你先别看。",
            "唔……被你摸着头，眼皮都要垂下来了。",
            "别一边摸一边盯着看呀，我会不好意思。",
            "轻轻碰一下就好，我不太习惯被这样对待。",
            "被你揉脸揉到不想说话了，就赖着你。",
            "我脸是不是很软？你、你笑什么呀。",
            "手放开的话，我会有点失落的哦。",
            "再摸一下……就一下，然后你把手放下。",
            "脸借你摸一会儿，别把我揉丑了。",
    };

    private static final String[] HAND_LINES = {
            "欸？你、你怎么又拉我的手呀……",
            "手……手给你牵着就是了，别捏那么紧啦。",
            "不要突然碰我的手指……痒痒的。",
            "我手有点凉……你不嫌弃的话，就握着吧。",
            "你每次都这样，先牵我的手，都不说一声。",
            "别乱摸手心……那里最怕痒了，真的。",
            "真是的……明明说好不许牵，手却自己伸过去了。",
            "唔……就牵一下下，一下下就好。",
            "喂，你的手好烫……我、我都要出汗了。",
            "再牵久一点……也不是不行啦。",
            "你怎么这么爱拉我的手呀，害得我心跳好快……",
            "偷偷说……我手心里都是汗，你、你别笑我。",
            "十指扣住的话……就不许随便松开了哦。",
            "你的手指比我的粗一圈，握着刚刚好。",
            "别在我手心画圈呀……我手会跟着你抖的。",
            "那只手也给我，不准只牵一只。",
            "这样牵着我，我要走不动路了啦。",
            "偷偷捏我一下是什么意思呀，我、我也捏回去。",
            "你手怎么这么暖……借我捂一会儿好不好。",
            "我手不听话，自己就贴上去了……不怪我。",
            "牵着牵着，好像也没那么害羞了……才怪。",
            "别在手心写字啦，痒得我想笑。",
            "你的手要是放开，我会假装不在意的哦。",
            "唔……被你这么牵着，我都不敢抬头了。",
            "要不要比比看，谁的手更烫一点？",
            "我数三下哦，三下以后你还不放，我就不客气了……一直牵着。",
            "手指缝里都是你的温度，好犯规。",
            "你别老是搓我手背呀，人家会想多的。",
            "牵这么久，是不是不舍得放开了？",
            "手借你一会儿……只借一会儿。",
    };

    private static final String[] PEEL_LINES = {
            "等、等一下……那里不可以随便碰的。",
            "唔……都褪到膝盖了，你别一直盯着看呀。",
            "全、全褪下来了……你、你这个坏人。",
            "白丝是要慢慢抹的哦，你手别那么急。",
            "呜……凉凉的，风一吹腿上全是鸡皮疙瘩。",
            "你怎么这么喜欢往下抹呀，坏心眼。",
            "袜子卡在脚踝那里了，你、你轻点。",
            "唔……眼看着就要褪完了，我有点不好意思。",
            "别笑我，腿都在打颤了。",
            "手往上一点就……不行不行，只能往下。",
            "白丝褪下来的时候，声音好羞耻。",
            "你看什么呢，眼睛快移开！",
            "只剩脚背了……你、你别摸脚趾。",
            "我自己会褪的，不用你动手……唔，好吧。",
            "都在你手上了，你还看不够吗。",
            "袜子都被你抹皱了，讨厌。",
            "呜……这样被看着，腿都要并起来了。",
            "慢一点慢一点，都还没到膝盖呢。",
            "你是不是偷偷练习过呀，动作这么熟练。",
            "褪到一半，我都不敢动了。",
            "你手好烫，隔着袜子都感觉得到。",
            "好丢脸……明明想自己脱的。",
            "再往下我就站不住了。",
            "袜子会滑下去的，不用你一直抹。",
            "唔……你怎么一点也不害羞呀。",
            "就这样吧，剩下的我自己来。",
            "别盯着脚看，很奇怪的吧。",
            "抹完了……你要装作什么都没看见。",
            "只褪一只可以吗，另一只留着。",
            "呜……下次不许这样了。",
    };

    private static final String[] WEAR_LINES = {
            "坏人，你就是喜欢脱了又给人穿上。",
            "帮我穿回去也不是不行……你手轻一点。",
            "刚才脱的时候那么利索，现在倒慢了。",
            "白丝要顺着抹上去的呀，你、你别乱扯。",
            "唔……被你这么一遍遍摸腿，腿都要软了。",
            "你手别伸那么里面啊，只到膝盖上面。",
            "穿个袜子都要盯着看，真是的。",
            "我抬一下腿……你别笑我笨。",
            "袜子被你这样往上抹，痒痒的。",
            "好人做到底，帮我穿整齐一点吧。",
            "谁允许你碰那里了……唔，继续吧。",
            "明明是你脱的，凭什么要你穿回来。",
            "这样一层层抹上去，好像在伺候我呢。",
            "你手法这么温柔，我都不好意思催你。",
            "别一边穿一边偷看我呀。",
            "袜子边缘要拉平的哦，皱了不好看。",
            "呜……膝盖那里，手放轻一点。",
            "你手指碰到大腿了……那里很敏感的。",
            "穿回来了……你还舍不得松手是不是。",
            "下次脱完记得自己负责穿回来。",
            "人家腿都被你摸熟了，讨厌。",
            "你能不能先问一句再动手？",
            "白丝穿回去的时候，凉凉的，怪舒服的。",
            "手上动作这么慢，是在故意撩我吗。",
            "穿好了……那你要不要说点什么。",
            "我刚才可没说喜欢被摸腿哦，别误会。",
            "你这样一遍遍来，我都要习惯你了。",
            "我腿有点发抖，你扶一下。",
            "好了好了，别再多摸了。",
            "下次再脱，我就自己来，不用你。",
    };

    private static final String[] PRIVATE_LINES = {
            "不行不行！那里不可以看，也不可以碰！",
            "呜……短裤是不许碰的，你、你手快拿开！",
            "那里是私处呀，你怎么可以伸手过来！",
            "别过来！再过来我就打你了，真的会打。",
            "喂喂喂！越界了，这里绝对不行！",
            "你、你先把双手举起来，让我看见。",
            "我刚才还觉得你挺正经的……哼。",
            "不许摸！短裤里面不是你该碰的地方。",
            "呜……我要生气了，刚刚那种好心情都没了。",
            "你手放在那里是想干嘛呀，快拿开啦！",
            "说好只是牵手摸摸头的，你别得寸进尺。",
            "我、我要喊人了哦……好了，我开玩笑的，但真的不行。",
            "那里我连自己都不太敢碰，你怎么敢。",
            "你乱摸什么呀！短裤是不是要被你扯掉了！",
            "不可以，真的不可以，那里是最后一条线。",
            "你手退回去，退到膝盖以上都不行！",
            "呜……你这样子，我要好几天不理你。",
            "别装作不小心呀，我看得清清楚楚。",
            "要说几遍才行，那里不行！",
            "我把腿并起来就是拒绝的意思，你懂的吧。",
            "你敢再往下一点点试试看。",
            "我是你女朋友，不是你随便摸的东西。",
            "那边凉凉的，你手一碰我就吓一跳。",
            "你刚才是不是故意的？老实说。",
            "短裤这里，看见了也不许碰。",
            "唔……你要真这样，我会哭的。",
            "手拿开，然后给我一个抱抱，我就当没发生过。",
            "再摸一次，我今天就不理你了。",
            "那里真的不行……你答应我，好不好。",
            "我生气的时候很可怕的，你别试。",
    };

    private static final String[] CHEST_LINES = {
            "呀——！你、你手放哪里啦……",
            "别突然碰那里啦，人家会害羞的……",
            "喂，你是不是故意的？明知道人家会站不稳……",
            "讨厌……被你这么一下，心跳得厉害，快停手啦。",
            "说好的只是牵手呢？你这个人真是……",
            "再、再这样我要生气了哦，就一点点生气那种。",
            "不许说出去，今天这件事只有你和我知道。",
            "……摸到的人要负责的哦，听见没有。",
            "呜……那里、那里不行的啦，人家还没准备好……",
            "你手一放上来我整个人都软了，别、别笑我……",
            "别这样……脸都要烧起来了，你都不看我的吗。",
            "小声一点啦，被人听到怎么办……你先把手指拿开。",
            "我、我要躲进被子里了哦，说了不许追过来。",
            "怎么会这么烫……才不是因为你，是今天天气热。",
            "那里很敏感的，你轻一点……真的只能一点点。",
            "讨厌啦，明明知道人家怕痒还故意这样，坏心眼。",
            "你再碰我就不理你了……唔，就三秒钟不理。",
            "不许看！你先转过头去，让人家把衣服拉好。",
            "人家心跳的声音……是不是全被你听见了，太丢脸了。",
            "唔……一下子没站稳，都怪你，你要扶着我。",
            "手指别乱走呀……人家会不自觉贴上来的。",
            "你就不能先问一声吗，这样突然袭击太犯规了。",
            "等一下下……让我缓一缓，好不好嘛。",
            "我们能不能先抱一会儿，别的等一下再说。",
            "妈妈说不能让人随便碰的……你到底算不算随便呀。",
            "声音小一点，你这样说，我会当真的。",
            "我、我要把手放你肩上了哦，站不住了。",
            "别在这里呀……回房间再说，好不好。",
            "你眼睛别那样看着我，人家会更没力气的。",
            "呜……赔我，把刚才那一下赔给我。",
    };

    private static final String[] TAIL_LINES = {
            "尾巴不可以摸！……唔，就、就一下。",
            "别碰尾巴……它会自己动的。",
            "尾巴不听话，你别看它。",
            "那是尾巴不是玩具啦，别一直抓着。",
            "尾巴根那里最敏感了……你、你手轻一点。",
            "你摸它它就会摇，我也不想的呀。",
            "别拽！会、会疼的……",
            "唔……被摸尾巴，我整个人都要软下去了。",
            "你怎么知道那里一摸我就躲不掉。",
            "尾巴自己贴上你的手了……不关我的事。",
            "别笑它在抖呀，还不是因为你。",
            "尾巴上的鳞片……摸起来不舒服吗？",
            "不许摸尾巴尖！那里太敏感了。",
            "我又不是猫，不是这么摸的啦……",
            "你手一碰，尾巴就不听我话了，讨厌。",
            "尾巴会缠上来的哦，你别怕。",
            "轻一点……尾巴根那里真的不行。",
            "唔……尾巴被你顺着摸，感觉好奇怪。",
            "别一只手摸尾巴一只手摸别的地方呀，太犯规了。",
            "尾巴藏到身后了，你找不到的……啊，找到了。",
            "尾巴是我的，你别老想着摸。",
            "刚才那一下，尾巴差点甩到你脸上吧，抱歉。",
            "尾巴会自己动的，你别以为是我在动。",
            "唔……被你摸得尾巴都翘起来了，太丢脸了。",
            "想摸的话……先问我一句好不好。",
            "尾巴上有水，凉凉的，你别嫌弃。",
            "你这样摸，我会想跟着你走的。",
            "尾巴收不回去了……都怪你。",
            "摸完要帮我理一理鳞片哦，弄乱了。",
            "尾巴……只能摸一会儿，一会儿就好。",
    };

    private String pickZone(int zone) {
        String[] arr;
        switch (zone) {
            case HeroView.ZONE_HEAD: arr = HEAD_LINES; break;
            case HeroView.ZONE_LEGS: arr = LEG_LINES; break;
            case HeroView.ZONE_FEET: arr = FOOT_LINES; break;
            case HeroView.ZONE_TAIL: arr = TAIL_LINES; break;
            case HeroView.ZONE_HAND: arr = HAND_LINES; break;
            case HeroView.ZONE_FACE: arr = FACE_LINES; break;
            case HeroView.ZONE_CHEST: arr = CHEST_LINES; break;
            case HeroView.ZONE_PRIVATE: arr = PRIVATE_LINES; break;
            default: arr = BODY_LINES;
        }
        return pickNoRepeat(arr);
    }

    // 每条分区台词各自记最近 20 次抽过的下标：20 次以内绝不重复，
    // 超过 20 次之后，老台词才会重新进入随机池
    private final java.util.IdentityHashMap<String[], java.util.ArrayDeque<Integer>> recentPool =
            new java.util.IdentityHashMap<String[], java.util.ArrayDeque<Integer>>();

    private String pickNoRepeat(String[] arr) {
        java.util.ArrayDeque<Integer> h = recentPool.get(arr);
        if (h == null) {
            h = new java.util.ArrayDeque<Integer>();
            recentPool.put(arr, h);
        }
        int tries = 0;
        int idx = rnd.nextInt(arr.length);
        while (h.contains(idx) && tries++ < 400) idx = rnd.nextInt(arr.length);
        h.addLast(idx);
        while (h.size() > 20) h.removeFirst();
        return arr[idx];
    }

    private String pick() {
        return LINES[rnd.nextInt(LINES.length)];
    }

    private void say(String text) {
        if (bubble == null) return;
        bubble.setText(text);
        // 轻微放大回弹＋上浮淡入，比单纯淡入更像“说话”
        bubble.setScaleX(0.94f);
        bubble.setScaleY(0.94f);
        bubble.setTranslationY(dp(10));
        bubble.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(230)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.1f))
                .start();
        if (hideBubble != null) ui.removeCallbacks(hideBubble);
        hideBubble = new Runnable() {
            @Override
            public void run() {
                bubble.animate().alpha(0f).translationY(-dp(10)).scaleX(0.96f).scaleY(0.96f)
                        .setDuration(300).start();
            }
        };
        ui.postDelayed(hideBubble, 4200);
    }

    private void openMain() {
        startActivity(new Intent(this, MainActivity.class));
        finish();
        overridePendingTransition(0, 0);
    }

    /** 底部一行"鱼鱼正在醒来…"；失败时变成可点重试 */
    private TextView wakeLine;
    private void addWakeLine(final FrameLayout root) {
        final TextView tv = new TextView(this);
        tv.setTextSize(11.5f);
        tv.setTextColor(0xCCDCE6FF);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(12));
        g.setColor(0x66152240);
        tv.setBackground(g);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(74);
        root.addView(tv, lp);
        wakeLine = tv;

        final String[] dots = {"鱼鱼正在醒来…", "鱼鱼正在醒来… ·", "鱼鱼正在醒来… ··"};
        final Runnable[] tick = new Runnable[1];
        final boolean[] alive = {true};
        tick[0] = new Runnable() {
            int i = 0;
            @Override
            public void run() {
                if (!alive[0] || wakeLine != tv) return;
                tv.setText(dots[i++ % dots.length]);
                ui.postDelayed(tick[0], 900);
            }
        };

        // 初始状态：正在起就转圈；已就绪就淡出；失败给可点重试
        if (EngineBoot.isReady() || LocalEngine.get(this).isRunning()) {
            tv.setVisibility(View.GONE);
        } else if (EngineBoot.state() == EngineBoot.FAILED || EngineBoot.state() == EngineBoot.SKIPPED) {
            showWakeFail(tv, EngineBoot.why());
        } else {
            EngineBoot.warm(this);
            ui.post(tick[0]);
        }

        EngineBoot.await(60000L, new EngineBoot.Waiter() {
            @Override
            public void onReady() {
                alive[0] = false;
                if (wakeLine == tv) {
                    tv.animate().alpha(0f).setDuration(400).withEndAction(new Runnable() {
                        @Override
                        public void run() { tv.setVisibility(View.GONE); }
                    }).start();
                }
            }

            @Override
            public void onFailed(String why) {
                alive[0] = false;
                if (wakeLine == tv) showWakeFail(tv, why);
            }
        });
    }

    private void showWakeFail(final TextView tv, String why) {
        tv.setText("鱼鱼没醒过来，点这里重试");
        tv.setTextColor(0xFFFFD9D9);
        tv.setClickable(true);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tv.setText("鱼鱼正在醒来…");
                tv.setTextColor(0xCCDCE6FF);
                tv.setClickable(false);
                EngineBoot.retry(WelcomeActivity.this);
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (EngineBoot.isReady()) { tv.setVisibility(View.GONE); return; }
                        if (EngineBoot.isStarting()) { tv.setText("鱼鱼正在醒来…"); }
                    }
                }, 1500);
            }
        });
    }

    /** 把 assets/sea_bg.mp4 铺满整屏循环播放，人物立在其上 */
    private void addSeaBackground(final FrameLayout root) {
        try {
            final VideoView vv = new VideoView(this);
            FrameLayout.LayoutParams vlp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            root.addView(vv, 0, vlp);
            sea = vv;

            // 轻微压暗，保证立绘和气泡有对比
            View scrim = new View(this);
            GradientDrawable sg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x55060E1C, 0x22060E1C, 0x66060E1C});
            scrim.setBackground(sg);
            FrameLayout.LayoutParams slp2 = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            root.addView(scrim, 1, slp2);

            vv.setOnPreparedListener(new android.media.MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(android.media.MediaPlayer mp) {
                    try {
                        mp.setLooping(true);
                        mp.setVolume(0f, 0f);
                        int vw = mp.getVideoWidth(), vh = mp.getVideoHeight();
                        if (vw > 0 && vh > 0 && root.getWidth() > 0) {
                            float sc = Math.max((float) root.getWidth() / vw, (float) root.getHeight() / vh);
                            FrameLayout.LayoutParams lp2 = new FrameLayout.LayoutParams(
                                    (int) (vw * sc), (int) (vh * sc));
                            lp2.gravity = Gravity.CENTER;
                            vv.setLayoutParams(lp2);
                        }
                    } catch (Throwable ignored) {}
                    vv.start();
                    seaReady = true;
                }
            });

            new Thread(new Runnable() {
                @Override
                public void run() {
                    final File f = new File(getCacheDir(), "sea_bg.mp4");
                    try {
                        boolean need = !f.exists() || f.length() < 500000;
                        if (need) {
                            InputStream in = getAssets().open("sea_bg.mp4");
                            FileOutputStream out = new FileOutputStream(f);
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                            out.flush();
                            out.close();
                            in.close();
                        }
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    vv.setVideoPath(f.getAbsolutePath());
                                } catch (Throwable ignored) {}
                            }
                        });
                    } catch (Throwable ignored) {}
                }
            }).start();
        } catch (Throwable ignored) {}
    }

    private Bitmap loadAsset(String name) {
        try {
            InputStream in = getAssets().open(name);
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            return b;
        } catch (Throwable e) {
            return null;
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (sea != null && seaReady) {
            try { sea.pause(); } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (sea != null && seaReady) {
            try { sea.start(); } catch (Throwable ignored) {}
        }
        // 被系统收掉过：回到 App 就悄悄补拉一次
        if (!LocalEngine.get(this).isRunning() && !EngineBoot.isStarting()) EngineBoot.warm(this);
    }

    @Override
    protected void onDestroy() {
        pet.setRunning(false);
        if (sea != null) { try { sea.stopPlayback(); } catch (Throwable ignored) {} }
        super.onDestroy();
    }

    /** 底部图标：心 / 聊天，用路径画，不依赖字体 */
    private static class IconView extends View {
        static final int HEART = 1;
        static final int CHAT = 2;

        private final int type;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        IconView(Context c, int type) {
            super(c);
            this.type = type;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(getResources().getDisplayMetrics().density * 1.6f);
            paint.setColor(0xFFC3CFE8);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float s = Math.min(w, h);
            if (type == HEART) {
                Path p = new Path();
                p.moveTo(cx, cy + s * 0.34f);
                p.cubicTo(cx - s * 0.46f, cy + s * 0.02f, cx - s * 0.36f, cy - s * 0.34f, cx, cy - s * 0.12f);
                p.cubicTo(cx + s * 0.36f, cy - s * 0.34f, cx + s * 0.46f, cy + s * 0.02f, cx, cy + s * 0.34f);
                canvas.drawPath(p, paint);
            } else {
                RectF r = new RectF(cx - s * 0.34f, cy - s * 0.24f, cx + s * 0.34f, cy + s * 0.20f);
                canvas.drawRoundRect(r, s * 0.14f, s * 0.14f, paint);
                Path tail = new Path();
                tail.moveTo(cx - s * 0.10f, cy + s * 0.18f);
                tail.lineTo(cx - s * 0.16f, cy + s * 0.33f);
                tail.lineTo(cx + s * 0.06f, cy + s * 0.18f);
                canvas.drawPath(tail, paint);
            }
        }
    }
}
