package com.nlhaiuy.keygen;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 密钥生成器：本机生成 asplayer 签名密钥（PKCS12）。
 * 无网络权限，密钥不离开设备；base64 由用户自行填入 GitHub Secrets。
 */
public class MainActivity extends Activity {

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private EditText aliasInput;
    private EditText passwordInput;
    private EditText confirmInput;
    private Button generateButton;
    private ProgressBar progressBar;
    private TextView statusText;
    private TextView fingerprintText;
    private Button copyBase64Button;
    private Button copyFingerprintButton;

    private String generatedBase64;
    private String generatedFingerprint;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(24);
        root.setPadding(padding, padding, padding, padding);

        TextView title = new TextView(this);
        title.setText("密钥生成器");
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView info = new TextView(this);
        info.setText("RSA 4096 · 自签名证书 · 有效期 10000 天 · PKCS12（.p12）\n"
                + "密钥只在本机生成，本应用无网络权限。");
        info.setPadding(0, dp(8), 0, dp(16));
        root.addView(info);

        root.addView(label("别名"));
        aliasInput = new EditText(this);
        aliasInput.setText("asplayer");
        aliasInput.setSingleLine(true);
        root.addView(aliasInput);

        root.addView(label("密钥库密码（至少 8 位，密钥与密钥库同一密码）"));
        passwordInput = passwordField();
        root.addView(passwordInput);

        root.addView(label("确认密码"));
        confirmInput = passwordField();
        root.addView(confirmInput);

        generateButton = new Button(this);
        generateButton.setText("生成密钥");
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        buttonParams.topMargin = dp(16);
        generateButton.setLayoutParams(buttonParams);
        generateButton.setOnClickListener(view -> generate());
        root.addView(generateButton);

        progressBar = new ProgressBar(this);
        progressBar.setIndeterminate(true);
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar);

        statusText = new TextView(this);
        statusText.setPadding(0, dp(12), 0, 0);
        root.addView(statusText);

        root.addView(label("证书 SHA-256 指纹"));
        fingerprintText = new TextView(this);
        fingerprintText.setTextIsSelectable(true);
        fingerprintText.setTypeface(Typeface.MONOSPACE);
        fingerprintText.setText("（生成后显示）");
        root.addView(fingerprintText);

        copyBase64Button = new Button(this);
        copyBase64Button.setText("复制 base64");
        copyBase64Button.setEnabled(false);
        copyBase64Button.setOnClickListener(view -> copySensitive(generatedBase64));
        root.addView(copyBase64Button);

        copyFingerprintButton = new Button(this);
        copyFingerprintButton.setText("复制指纹");
        copyFingerprintButton.setEnabled(false);
        copyFingerprintButton.setOnClickListener(view -> copySensitive(generatedFingerprint));
        root.addView(copyFingerprintButton);

        TextView warning = new TextView(this);
        warning.setText("文件保存在「下载/release.p12」，请另行备份。\n"
                + "密码忘了无法找回。base64 和密码只填 GitHub Secrets，不要发给任何人。");
        warning.setPadding(0, dp(16), 0, 0);
        root.addView(warning);

        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(root);
        setContentView(scrollView);
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private TextView label(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setPadding(0, dp(12), 0, dp(4));
        return label;
    }

    private EditText passwordField() {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return field;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void generate() {
        String alias = aliasInput.getText().toString().trim();
        char[] password = passwordInput.getText().toString().toCharArray();
        char[] confirm = confirmInput.getText().toString().toCharArray();
        try {
            if (alias.isEmpty()) {
                statusText.setText("别名不能为空。");
                return;
            }
            if (password.length < 8) {
                statusText.setText("密码至少 8 位。");
                return;
            }
            if (!Arrays.equals(password, confirm)) {
                statusText.setText("两次密码不一致。");
                return;
            }
        } finally {
            Arrays.fill(confirm, '\0');
        }

        generateButton.setEnabled(false);
        copyBase64Button.setEnabled(false);
        copyFingerprintButton.setEnabled(false);
        progressBar.setVisibility(View.VISIBLE);
        statusText.setText("正在生成 RSA 4096 密钥，可能需要几秒到几十秒…");

        executor.execute(() -> {
            try {
                KeyGenCore.Result result = KeyGenCore.generate(alias, password);
                String savedName = saveToDownloads(result.pkcs12);
                String base64 = Base64.encodeToString(result.pkcs12, Base64.NO_WRAP);
                mainHandler.post(() -> {
                    generatedBase64 = base64;
                    generatedFingerprint = result.sha256Fingerprint;
                    fingerprintText.setText(result.sha256Fingerprint);
                    statusText.setText("生成成功，已保存到「下载/" + savedName + "」。\n"
                            + "点「复制 base64」后填入 GitHub Secrets。");
                    copyBase64Button.setEnabled(true);
                    copyFingerprintButton.setEnabled(true);
                    finishGenerating();
                });
            } catch (Exception error) {
                mainHandler.post(() -> {
                    statusText.setText("生成失败：" + error.getMessage());
                    finishGenerating();
                });
            } finally {
                Arrays.fill(password, '\0');
            }
        });
    }

    private void finishGenerating() {
        progressBar.setVisibility(View.GONE);
        generateButton.setEnabled(true);
    }

    private String saveToDownloads(byte[] content) throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, "release.p12");
        values.put(MediaStore.Downloads.MIME_TYPE, "application/x-pkcs12");
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        values.put(MediaStore.Downloads.IS_PENDING, 1);

        Uri uri = getContentResolver().insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IllegalStateException("无法在下载目录创建文件");
        }
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) {
                throw new IllegalStateException("无法写入下载目录");
            }
            out.write(content);
        }
        values.clear();
        values.put(MediaStore.Downloads.IS_PENDING, 0);
        getContentResolver().update(uri, values, null, null);

        String displayName = "release.p12";
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{MediaStore.Downloads.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                displayName = cursor.getString(0);
            }
        }
        return displayName;
    }

    private void copySensitive(String text) {
        if (text == null) {
            return;
        }
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("keygen", text);
        if (Build.VERSION.SDK_INT >= 33) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        clipboard.setPrimaryClip(clip);
        Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
    }
}
