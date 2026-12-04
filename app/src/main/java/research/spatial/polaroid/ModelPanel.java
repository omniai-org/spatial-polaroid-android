package research.spatial.polaroid;

import static research.spatial.polaroid.PolaroidDesign.*;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.ArrayList;
import java.util.List;

import research.spatial.sdk.ModelStore;

final class ModelPanel {
    record Source(String name, String base, boolean needsToken) {
        String page() {
            int resolve = base.indexOf("/resolve/");
            return resolve < 0 ? base : base.substring(0, resolve);
        }
    }

    interface Actions {
        void accept();
        void download(Source source, String hfToken, String msToken);
        void local();
        void useInstalled();
    }

    private final Dialog dialog;
    private final PolaroidDesign design;
    private final TextView status;
    private final ProgressBar progress;
    private final Button close;
    private final List<Button> choices = new ArrayList<>();
    private final CheckBox consent;
    private EditText hfToken, msToken;
    private boolean moving;

    ModelPanel(Activity activity, PolaroidDesign design, List<Source> sources,
               boolean accepted, boolean installed, Actions actions) {
        this.design = design;
        dialog = new Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(SHELL);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view,insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            return insets;
        });

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(design.dp(20), 0, design.dp(20), 0);
        TextView title = design.title("空间模型", 24);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        close = design.pill("关闭", false, dialog::dismiss);
        header.addView(close, new LinearLayout.LayoutParams(-2, -2));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(design.dp(20), design.dp(12), design.dp(20), design.dp(12));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout state = design.card(content, "模型状态");
        state.addView(design.text("Group 4 · 768 · 296 MB", 13, MUTED));
        status = design.text(installed ? "模型已安装" : "模型未安装", 15, installed ? SUCCESS : INK);
        status.setPadding(0, design.dp(6), 0, 0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        state.addView(status);
        progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(SHUTTER));
        progress.setVisibility(View.GONE);
        state.addView(progress, new LinearLayout.LayoutParams(-1, design.dp(8)));

        LinearLayout terms = design.card(content, "模型许可");
        terms.addView(design.text("本权重是 SHARP 的修改版，仅限非商业研究。", 15, INK));
        link(activity, terms, "查看完整许可", ModelStore.LICENSE_URL);
        terms.addView(design.text("Apple Machine Learning Research Model is licensed under the Apple Machine Learning Research Model License Agreement.", 13, MUTED));
        TextView details = design.text("B4+L4 架构，薄前景投影损失微调，INT4 K-means 后训练量化。照片仅在本机处理。", 13, MUTED);
        details.setPadding(0, design.dp(7), 0, 0);
        terms.addView(details);
        consent = new CheckBox(activity);
        consent.setText("我已阅读并同意模型许可");
        consent.setTextSize(15);
        consent.setTextColor(INK);
        consent.setButtonTintList(android.content.res.ColorStateList.valueOf(SUCCESS));
        consent.setChecked(accepted);
        consent.setMinHeight(design.dp(48));
        if (!installed || !accepted) terms.addView(consent);

        if (installed && !accepted) {
            choice(terms, "继续", true, () -> { actions.accept(); actions.useInstalled(); });
        } else if (!installed) {
            if (sources.size() > 1) {
                LinearLayout auto = design.card(content, "自动选择");
                auto.addView(design.text("按列表顺序尝试，失败时切换到下一站。", 14, MUTED));
                choice(auto, "自动选择下载来源", true, () -> download(actions, null));
            }
            for (Source source : sources) {
                LinearLayout card = design.card(content, source.name());
                link(activity, card, "打开模型仓库", source.page());
                if (source.needsToken()) {
                    card.addView(design.text("在仓库接受许可后，填写该仓库的读取令牌。", 13, MUTED));
                    EditText edit = new EditText(activity);
                    edit.setTextColor(INK);
                    edit.setHintTextColor(MUTED);
                    edit.setHint("访问令牌");
                    edit.setTextSize(15);
                    edit.setSingleLine(true);
                    edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
                    edit.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
                    card.addView(edit, new LinearLayout.LayoutParams(-1, -2));
                    if (source.name().equals("Hugging Face")) hfToken = edit;
                    else msToken = edit;
                } else {
                    card.addView(design.text("无需平台令牌。", 13, MUTED));
                }
                choice(card, "从 " + source.name() + " 下载", true, () -> download(actions, source));
            }
            LinearLayout local = design.card(content, "本地权重");
            local.addView(design.text("选择包含 ONNX 模型和外部权重的文件夹。", 14, MUTED));
            choice(local, "从本地文件夹安装", false, () -> { actions.accept(); actions.local(); });
        }
        consent.setOnCheckedChangeListener((button, checked) -> updateControls());
        updateControls();
        dialog.setContentView(root);
        var window = dialog.getWindow();
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            window.setStatusBarColor(SHELL);
            window.setNavigationBarColor(SHELL);
        }
    }

    void show() {
        dialog.show();
        var window=dialog.getWindow();
        window.setLayout(-1, -1);
        View decor=window.getDecorView();
        var controller=WindowCompat.getInsetsController(window, decor);
        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);
    }

    void dismiss() { dialog.dismiss(); }

    private void download(Actions actions, Source source) {
        actions.accept();
        actions.download(source, token(hfToken), token(msToken));
    }

    private static String token(EditText field) {
        return field == null ? "" : field.getText().toString().trim();
    }

    private void link(Activity activity, LinearLayout parent, String label, String uri) {
        TextView view = design.text(label, 14, SHUTTER);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setMinHeight(design.dp(48));
        view.setOnClickListener(v -> {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uri)));
            } catch (android.content.ActivityNotFoundException error) {
                message("此设备没有可打开链接的浏览器。", false, -1, true);
            }
        });
        parent.addView(view);
    }

    private void choice(LinearLayout parent, String label, boolean primary, Runnable action) {
        Button button = design.pill(label, primary, action);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, -2);
        row.topMargin = design.dp(10);
        parent.addView(button, row);
        choices.add(button);
    }

    void message(String text, boolean running, int percent, boolean error) {
        moving = running;
        status.setText(text);
        status.setTextColor(error ? ERROR : INK);
        status.setBackground(error ? design.shape(ERROR_SURFACE, 12, 0) : null);
        status.setPadding(error ? design.dp(8) : 0, design.dp(6), error ? design.dp(8) : 0, design.dp(6));
        progress.setVisibility(running ? View.VISIBLE : View.GONE);
        progress.setIndeterminate(percent < 0);
        if (percent >= 0) progress.setProgress(percent);
        updateControls();
    }

    private void updateControls() {
        close.setEnabled(!moving);
        dialog.setCancelable(!moving);
        consent.setEnabled(!moving);
        if (hfToken != null) hfToken.setEnabled(!moving);
        if (msToken != null) msToken.setEnabled(!moving);
        for (Button button : choices) {
            button.setEnabled(!moving && consent.isChecked());
            button.setAlpha(button.isEnabled() ? 1 : .45f);
        }
    }
}
