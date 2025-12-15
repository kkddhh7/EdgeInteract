package com.example.photoviewer;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.appbar.MaterialToolbar;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 🔹 기능 2: YOLO 감지 이미지 전체 화면 보기
 * 
 * 목록에서 감지 이미지를 클릭하면 전체 화면으로 크게 볼 수 있는 Activity.
 * 감지된 객체명(text 필드)을 하단에 표시한다.
 */
public class FullscreenImageActivity extends AppCompatActivity {

    private int postId = -1;
    private String label = "unknown";
    private String personName = "";
    private String detectedAt = null;
    private String baseUrl;
    private String token;
    private String edgeId;
    private int bboxX1 = -1;
    private int bboxY1 = -1;
    private int bboxX2 = -1;
    private int bboxY2 = -1;
    private Bitmap loadedBitmap = null;

    private MaterialToolbar toolbar;
    private ImageView imageView;
    private TextView dateView;
    private TextView labelView;
    private TextView personView;
    private TextView edgeView;
    private EditText inputTts;
    private EditText inputPersonName;
    private Button btnViewPersonCrop;
    private View visitorTtsPanel;
    private View friendNamePanel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_fullscreen_image);

        baseUrl = ApiConfig.getBaseUrl();
        token = ApiConfig.getToken();
        edgeId = ApiConfig.getEdgeId();

        toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        imageView = findViewById(R.id.fullscreenImageView);
        dateView = findViewById(R.id.fullscreenDate);
        labelView = findViewById(R.id.fullscreenLabel);
        personView = findViewById(R.id.tvPerson);
        edgeView = findViewById(R.id.tvEdge);
        visitorTtsPanel = findViewById(R.id.visitorTtsPanel);
        friendNamePanel = findViewById(R.id.friendNamePanel);
        inputTts = findViewById(R.id.inputTts);
        inputPersonName = findViewById(R.id.inputPersonName);

        Button btnIntruder = findViewById(R.id.btnMarkIntruder);
        Button btnVisitor = findViewById(R.id.btnMarkVisitor);
        Button btnFriend = findViewById(R.id.btnMarkFriend);
        btnViewPersonCrop = findViewById(R.id.btnViewPersonCrop);

        // Intent에서 데이터 받기
        Intent intent = getIntent();
        String imageUrl = intent.getStringExtra("imageUrl");
        String title = intent.getStringExtra("title");
        String date = intent.getStringExtra("date");
        label = intent.getStringExtra("label") != null ? intent.getStringExtra("label") : "unknown";
        personName = intent.getStringExtra("personName") != null ? intent.getStringExtra("personName") : "";
        postId = intent.getIntExtra("postId", -1);
        bboxX1 = intent.getIntExtra("bboxX1", -1);
        bboxY1 = intent.getIntExtra("bboxY1", -1);
        bboxX2 = intent.getIntExtra("bboxX2", -1);
        bboxY2 = intent.getIntExtra("bboxY2", -1);
        String edgeFromIntent = intent.getStringExtra("edgeId");
        if (edgeFromIntent != null && !edgeFromIntent.isEmpty()) edgeId = edgeFromIntent;

        visitorTtsPanel.setVisibility("visitor".equalsIgnoreCase(label) ? View.VISIBLE : View.GONE);
        friendNamePanel.setVisibility(View.GONE);
        updateSummaryText(date);

        if (imageUrl != null && !imageUrl.isEmpty()) {
            loadImage(imageUrl);
        } else if (postId > 0) {
            toolbar.setTitle("불러오는 중...");
            dateView.setText("감지: -");
            fetchAndRenderPost(postId);
        } else {
            Toast.makeText(this, "이미지 정보를 불러올 수 없습니다.", Toast.LENGTH_SHORT).show();
        }

        btnViewPersonCrop.setOnClickListener(v -> onClickViewPersonCrop());

        btnIntruder.setOnClickListener(v -> {
            visitorTtsPanel.setVisibility(View.GONE);
            friendNamePanel.setVisibility(View.GONE);
            updateLabelAndCommand("intruder", null, null, true);
        });

        btnVisitor.setOnClickListener(v -> {
            friendNamePanel.setVisibility(View.GONE);
            if (visitorTtsPanel.getVisibility() != View.VISIBLE) {
                visitorTtsPanel.setVisibility(View.VISIBLE);
                if (inputTts.getText() == null || inputTts.getText().toString().trim().isEmpty()) {
                    inputTts.setText("잠시만 기다려 주세요.");
                }
                inputTts.requestFocus();
                return;
            }
            String ttsText = inputTts.getText() != null ? inputTts.getText().toString().trim() : "";
            if (ttsText.isEmpty()) {
                Toast.makeText(this, "안내 멘트를 입력하세요.", Toast.LENGTH_SHORT).show();
                return;
            }
            updateLabelAndCommand("visitor", ttsText, null, true);
        });

        btnFriend.setOnClickListener(v -> {
            visitorTtsPanel.setVisibility(View.GONE);
            if (friendNamePanel.getVisibility() != View.VISIBLE) {
                friendNamePanel.setVisibility(View.VISIBLE);
                inputPersonName.requestFocus();
                return;
            }
            String friendName = inputPersonName.getText() != null ? inputPersonName.getText().toString().trim() : "";
            if (friendName.isEmpty()) {
                Toast.makeText(this, "지인 이름을 입력하세요.", Toast.LENGTH_SHORT).show();
                return;
            }
            registerFriend(friendName);
        });
    }

    private void updateSummaryText(String date) {
        if (date != null && !date.isEmpty()) {
            detectedAt = date;
        }
        String dateStr = detectedAt;
        toolbar.setTitle(formatTitle());
        labelView.setText((label != null ? label : "unknown").toUpperCase(java.util.Locale.getDefault()));
        if ("intruder".equalsIgnoreCase(label)) labelView.setBackgroundResource(R.drawable.bg_chip_intruder);
        else if ("visitor".equalsIgnoreCase(label)) labelView.setBackgroundResource(R.drawable.bg_chip_visitor);
        else if ("friend".equalsIgnoreCase(label) || "owner".equalsIgnoreCase(label)) labelView.setBackgroundResource(R.drawable.bg_chip_friend);
        else labelView.setBackgroundResource(R.drawable.bg_chip_unknown);

        String relative = TimeUtils.toRelativeTime(TimeUtils.parseIsoDate(dateStr));
        String absolute = TimeUtils.formatDateTime(TimeUtils.parseIsoDate(dateStr));
        if ("-".equals(relative) && "-".equals(absolute)) dateView.setText("감지: -");
        else if ("-".equals(absolute)) dateView.setText("감지: " + relative);
        else dateView.setText("감지: " + relative + " · " + absolute);

        String person = (personName != null && !personName.trim().isEmpty()) ? personName.trim() : "unknown";
        personView.setText("사람: " + person);
        edgeView.setText("Edge: " + (edgeId != null && !edgeId.isEmpty() ? edgeId : "-"));
    }

    private String formatTitle() {
        String l = label != null ? label.trim().toLowerCase(java.util.Locale.getDefault()) : "unknown";
        if ("intruder".equals(l)) return "침입자 감지";
        if ("visitor".equals(l)) return "방문자 감지";
        if ("owner".equals(l)) return "집주인 감지";
        if ("friend".equals(l)) {
            if (personName != null && !personName.trim().isEmpty()) return personName.trim() + " 감지";
            return "지인 감지";
        }
        return "미확인 인물 감지";
    }

    private void registerFriend(String friendName) {
        if (postId < 0) {
            Toast.makeText(this, "포스트 ID가 없습니다.", Toast.LENGTH_SHORT).show();
            return;
        }

        new Thread(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("label", "friend");
                payload.put("edge_id", edgeId);
                payload.put("person_name", friendName);

                URL url = new URL(baseUrl + "/api_root/Post/" + postId + "/");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("PATCH");
                conn.setRequestProperty("Authorization", "Token " + token);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("X-HTTP-Method-Override", "PATCH");
                conn.setDoOutput(true);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.toString().getBytes("UTF-8"));
                }

                int code = conn.getResponseCode();
                boolean success = code >= 200 && code < 300;
                boolean cmdOk = success && queueCommand("register_friend", friendName);
                runOnUiThread(() -> {
                    if (!success) {
                        Toast.makeText(this, "업데이트 실패 (" + code + ")", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    label = "friend";
                    personName = friendName;
                    friendNamePanel.setVisibility(View.GONE);
                    updateSummaryText(null);
                    Toast.makeText(this, cmdOk ? "지인 등록 요청됨" : "라벨 변경 완료 (등록 명령 실패)", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "에러: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void onClickViewPersonCrop() {
        if (loadedBitmap == null) {
            Toast.makeText(this, "이미지를 불러오는 중입니다.", Toast.LENGTH_SHORT).show();
            return;
        }

        int[] bbox = getValidBbox();
        if (bbox != null) {
            showCroppedPerson(bbox[0], bbox[1], bbox[2], bbox[3]);
            return;
        }

        if (postId <= 0) {
            Toast.makeText(this, "사람 영역 정보가 없습니다.", Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(this, "사람 영역 정보를 불러오는 중...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            int[] fetched = fetchBboxByPostId(postId);
            runOnUiThread(() -> {
                if (fetched == null) {
                    Toast.makeText(this, "사람 영역 정보가 없습니다.", Toast.LENGTH_SHORT).show();
                    return;
                }
                bboxX1 = fetched[0];
                bboxY1 = fetched[1];
                bboxX2 = fetched[2];
                bboxY2 = fetched[3];
                showCroppedPerson(bboxX1, bboxY1, bboxX2, bboxY2);
            });
        }).start();
    }

    private int[] getValidBbox() {
        if (bboxX1 < 0 || bboxY1 < 0 || bboxX2 <= bboxX1 || bboxY2 <= bboxY1) return null;
        return new int[]{bboxX1, bboxY1, bboxX2, bboxY2};
    }

    private int[] fetchBboxByPostId(int postId) {
        try {
            URL url = new URL(baseUrl + "/api_root/Post/" + postId + "/");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "Token " + token);
            conn.setConnectTimeout(5_000);
            conn.setReadTimeout(5_000);
            int code = conn.getResponseCode();
            if (code != 200) return null;

            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            JSONObject obj = new JSONObject(sb.toString());

            if (obj.isNull("bbox_x1") || obj.isNull("bbox_y1") || obj.isNull("bbox_x2") || obj.isNull("bbox_y2")) {
                return null;
            }
            int x1 = obj.optInt("bbox_x1", -1);
            int y1 = obj.optInt("bbox_y1", -1);
            int x2 = obj.optInt("bbox_x2", -1);
            int y2 = obj.optInt("bbox_y2", -1);
            if (x1 < 0 || y1 < 0 || x2 <= x1 || y2 <= y1) return null;
            return new int[]{x1, y1, x2, y2};
        } catch (Exception e) {
            Log.w("FULLSCREEN", "bbox fetch failed", e);
            return null;
        }
    }

    private void showCroppedPerson(int x1, int y1, int x2, int y2) {
        if (loadedBitmap == null) return;

        int bw = loadedBitmap.getWidth();
        int bh = loadedBitmap.getHeight();
        int cx1 = Math.max(0, Math.min(x1, bw - 1));
        int cy1 = Math.max(0, Math.min(y1, bh - 1));
        int cx2 = Math.max(0, Math.min(x2, bw));
        int cy2 = Math.max(0, Math.min(y2, bh));
        int w = cx2 - cx1;
        int h = cy2 - cy1;
        if (w <= 0 || h <= 0) {
            Toast.makeText(this, "사람 영역 정보가 올바르지 않습니다.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Bitmap cropped = Bitmap.createBitmap(loadedBitmap, cx1, cy1, w, h);
            ImageView cropView = new ImageView(this);
            cropView.setImageBitmap(cropped);
            cropView.setAdjustViewBounds(true);
            cropView.setScaleType(ImageView.ScaleType.FIT_CENTER);

            new AlertDialog.Builder(this)
                    .setTitle("감지한 사람")
                    .setView(cropView)
                    .setPositiveButton("닫기", null)
                    .show();
        } catch (Exception e) {
            Log.w("FULLSCREEN", "crop failed", e);
            Toast.makeText(this, "자르기 실패: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void loadImage(String imageUrl) {
        new Thread(() -> {
            try {
                URL url = new URL(imageUrl);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                InputStream inputStream = conn.getInputStream();
                Bitmap bitmap = BitmapFactory.decodeStream(inputStream);
                inputStream.close();

                imageView.post(() -> {
                    loadedBitmap = bitmap;
                    imageView.setImageBitmap(bitmap);
                });
            } catch (Exception e) {
                Log.w("FULLSCREEN", "image load failed", e);
            }
        }).start();
    }

    private void fetchAndRenderPost(int postId) {
        new Thread(() -> {
            try {
                URL url = new URL(baseUrl + "/api_root/Post/" + postId + "/");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("Authorization", "Token " + token);
                conn.setConnectTimeout(5_000);
                conn.setReadTimeout(5_000);

                int code = conn.getResponseCode();
                if (code != 200) {
                    runOnUiThread(() ->
                            Toast.makeText(this, "포스트 조회 실패 (" + code + ")", Toast.LENGTH_SHORT).show());
                    return;
                }

                BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                JSONObject obj = new JSONObject(sb.toString());

                String fetchedImageUrl = obj.optString("image", "");
                String fetchedTitle = obj.optString("title", "");
                String fetchedDate = obj.optString("published_date", obj.optString("created_date", ""));
                String fetchedLabel = obj.optString("label", "unknown");
                String fetchedPerson = obj.optString("person_name", "");
                String fetchedEdgeId = obj.optString("edge_id", "");
                Integer fetchedX1 = obj.isNull("bbox_x1") ? null : obj.optInt("bbox_x1", -1);
                Integer fetchedY1 = obj.isNull("bbox_y1") ? null : obj.optInt("bbox_y1", -1);
                Integer fetchedX2 = obj.isNull("bbox_x2") ? null : obj.optInt("bbox_x2", -1);
                Integer fetchedY2 = obj.isNull("bbox_y2") ? null : obj.optInt("bbox_y2", -1);

                runOnUiThread(() -> {
                    label = fetchedLabel;
                    personName = fetchedPerson;
                    if (fetchedEdgeId != null && !fetchedEdgeId.isEmpty()) edgeId = fetchedEdgeId;
                    if (fetchedX1 != null && fetchedY1 != null && fetchedX2 != null && fetchedY2 != null) {
                        bboxX1 = fetchedX1;
                        bboxY1 = fetchedY1;
                        bboxX2 = fetchedX2;
                        bboxY2 = fetchedY2;
                    }
                    visitorTtsPanel.setVisibility("visitor".equalsIgnoreCase(label) ? View.VISIBLE : View.GONE);
                    friendNamePanel.setVisibility(View.GONE);
                    updateSummaryText(fetchedDate);
                });

                if (fetchedImageUrl != null && !fetchedImageUrl.isEmpty()) {
                    loadImage(fetchedImageUrl);
                } else {
                    runOnUiThread(() ->
                            Toast.makeText(this, "이미지 URL이 없습니다.", Toast.LENGTH_SHORT).show());
                }
            } catch (Exception e) {
                Log.w("FULLSCREEN", "post fetch failed", e);
                runOnUiThread(() ->
                        Toast.makeText(this, "포스트 조회 실패: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void updateLabelText() {
        updateSummaryText(null);
    }

    private void updateLabelAndCommand(String newLabel, String ttsText, String friendName, boolean sendCommand) {
        if (postId < 0) {
            Toast.makeText(this, "포스트 ID가 없습니다.", Toast.LENGTH_SHORT).show();
            return;
        }

        new Thread(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("label", newLabel);
                payload.put("edge_id", edgeId);
                if (friendName != null && !friendName.isEmpty()) {
                    payload.put("person_name", friendName);
                }

                URL url = new URL(baseUrl + "/api_root/Post/" + postId + "/");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("PATCH");
                conn.setRequestProperty("Authorization", "Token " + token);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("X-HTTP-Method-Override", "PATCH");
                conn.setDoOutput(true);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.toString().getBytes("UTF-8"));
                }

                int code = conn.getResponseCode();
                boolean success = code >= 200 && code < 300;
                boolean commandSent = false;

                if (success && sendCommand) {
                    if ("intruder".equals(newLabel)) {
                        commandSent = queueCommand("intruder_alert", null);
                    } else if (ttsText != null && !ttsText.isEmpty()) {
                        commandSent = queueCommand("play_tts", ttsText);
                    }
                }

                boolean finalCommandSent = commandSent;
                int finalCode = code;
                runOnUiThread(() -> {
                    if (success) {
                        label = newLabel;
                        if (friendName != null && !friendName.isEmpty()) personName = friendName;
                        visitorTtsPanel.setVisibility("visitor".equalsIgnoreCase(label) ? View.VISIBLE : View.GONE);
                        friendNamePanel.setVisibility(View.GONE);
                        updateSummaryText(null);
                        String toast = "상태 업데이트 완료 (" + finalCode + ")";
                        if (sendCommand) {
                            toast += finalCommandSent ? " / 명령 전송" : " / 명령 전송 실패";
                        }
                        Toast.makeText(this, toast, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "업데이트 실패 (" + finalCode + ")", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "에러: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private boolean queueCommand(String action, String text) {
        try {
            JSONObject cmd = new JSONObject();
            cmd.put("edge_id", edgeId);
            cmd.put("post", postId);
            cmd.put("action", action);
            if (text != null && !text.isEmpty()) cmd.put("text", text);
            cmd.put("volume", 90);

            URL url = new URL(baseUrl + "/api_root/command/");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", "Token " + token);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(cmd.toString().getBytes("UTF-8"));
            }
            int code = conn.getResponseCode(); // trigger request
            if (code >= 200 && code < 300) {
                return true;
            }
            runOnUiThread(() ->
                    Toast.makeText(this, "커맨드 전송 실패 (" + code + ")", Toast.LENGTH_SHORT).show());
            return false;
        } catch (Exception e) {
            runOnUiThread(() -> Toast.makeText(this, "커맨드 전송 실패: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            return false;
        }
    }
}
