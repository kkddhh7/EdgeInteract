package com.example.photoviewer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.widget.ImageButton;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.SearchView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.TaskStackBuilder;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.switchmaterial.SwitchMaterial;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    TextView textView;
    TextView tvCountIntruder;
    TextView tvCountUnknown;
    TextView tvCountVisitor;
    TextView tvLastDetected;
    CloadImage taskDownload;
    private static final int PICK_IMAGE_REQUEST = 1;
    private Uri imageUri;
    private String apiBaseUrl;
    private String token;
    private String edgeId;
    private static final String NOTIFICATION_CHANNEL_ID = "new_posts";
    private static final int NOTIFICATION_ID_NEW_POST = 1001;
    private static final int REQ_POST_NOTIFICATIONS = 1002;
    private static final long LATEST_ID_POLL_INTERVAL_MS = 2_000; // 1~3초 권장
    private Handler latestIdHandler;
    private Runnable latestIdRunnable;
    private long lastRefreshMs = 0;
    private static final long AUTO_REFRESH_COOLDOWN_MS = 3_000;
    private int lastKnownLatestId = 0;
    private int lastNotifiedLatestId = 0;
    private MaterialButtonToggleGroup groupMode;
    private SwitchMaterial switchWelcome;
    private SwitchMaterial switchAutoVisitorTts;
    private ImageButton btnToggleSearch;
    private ImageButton btnToggleFilters;
    private MaterialButtonToggleGroup groupTimeFilter;
    private MaterialButtonToggleGroup groupLabelFilter;
    private View rowFilterHeader;
    private View filterContent;
    private TextView tvFilterSummary;
    private SearchView searchView;
    private ImageAdapter.TimeFilter selectedTimeFilter = ImageAdapter.TimeFilter.ALL;
    private String selectedLabel = "all";
    private String currentQuery = "";
    private boolean isAwayMode = false;
    private boolean filtersExpanded = false;

    RecyclerView recyclerView;
    ImageAdapter adapter;
    List<PostItem> postList = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        textView = findViewById(R.id.textView);
        tvCountIntruder = findViewById(R.id.tvCountIntruder);
        tvCountUnknown = findViewById(R.id.tvCountUnknown);
        tvCountVisitor = findViewById(R.id.tvCountVisitor);
        tvLastDetected = findViewById(R.id.tvLastDetected);
        recyclerView = findViewById(R.id.recyclerView);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        apiBaseUrl = ApiConfig.getBaseUrl();
        token = ApiConfig.getToken();
        edgeId = ApiConfig.getEdgeId();
        latestIdHandler = new Handler(Looper.getMainLooper());
        SharedPreferences prefs = getSharedPreferences("notify", MODE_PRIVATE);
        lastKnownLatestId = prefs.getInt("lastLatestId", 0);
        lastNotifiedLatestId = prefs.getInt("lastNotifiedLatestId", 0);
        createNotificationChannel();
        ensureNotificationPermission();
        if ("REPLACE_WITH_SERVER_TOKEN".equals(token)) {
            Toast.makeText(this, "local.properties에 SERVER_TOKEN을 설정하세요.", Toast.LENGTH_LONG).show();
        }

        SharedPreferences uiPrefs = getSharedPreferences("ui", MODE_PRIVATE);
        isAwayMode = uiPrefs.getBoolean("away_mode", false);
        filtersExpanded = uiPrefs.getBoolean("filters_expanded", false);

        groupMode = findViewById(R.id.groupMode);
        switchWelcome = findViewById(R.id.switchWelcome);
        switchAutoVisitorTts = findViewById(R.id.switchAutoVisitorTts);
        btnToggleSearch = findViewById(R.id.btnToggleSearch);
        btnToggleFilters = findViewById(R.id.btnToggleFilters);
        groupTimeFilter = findViewById(R.id.groupTimeFilter);
        groupLabelFilter = findViewById(R.id.groupLabelFilter);
        rowFilterHeader = findViewById(R.id.rowFilterHeader);
        filterContent = findViewById(R.id.filterContent);
        tvFilterSummary = findViewById(R.id.tvFilterSummary);
        searchView = findViewById(R.id.searchView);
        Button btnQuickTts = findViewById(R.id.btnQuickTts);
        Button btnQuickSiren = findViewById(R.id.btnQuickSiren);
        Button btnQuickRegisterFriend = findViewById(R.id.btnQuickRegisterFriend);

        setFiltersExpanded(filtersExpanded);

        View.OnClickListener toggleFiltersClickListener = v -> {
            setFiltersExpanded(!filtersExpanded);
            uiPrefs.edit().putBoolean("filters_expanded", filtersExpanded).apply();
        };
        if (rowFilterHeader != null) rowFilterHeader.setOnClickListener(toggleFiltersClickListener);
        if (btnToggleFilters != null) btnToggleFilters.setOnClickListener(toggleFiltersClickListener);

        groupMode.check(isAwayMode ? R.id.btnModeAway : R.id.btnModeHome);
        groupMode.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            isAwayMode = checkedId == R.id.btnModeAway;
            uiPrefs.edit().putBoolean("away_mode", isAwayMode).apply();
            updateStatusText(postList);
        });

        boolean welcomeEnabled = uiPrefs.getBoolean("welcome_enabled", true);
        boolean autoVisitorTtsEnabled = uiPrefs.getBoolean("auto_visitor_tts_enabled", false);
        switchWelcome.setChecked(welcomeEnabled);
        switchAutoVisitorTts.setChecked(autoVisitorTtsEnabled);

        switchWelcome.setOnCheckedChangeListener((buttonView, isChecked) -> {
            uiPrefs.edit().putBoolean("welcome_enabled", isChecked).apply();
            queueEdgeCommand("set_welcome_enabled", isChecked ? "1" : "0", null, false);
        });
        switchAutoVisitorTts.setOnCheckedChangeListener((buttonView, isChecked) -> {
            uiPrefs.edit().putBoolean("auto_visitor_tts_enabled", isChecked).apply();
            queueEdgeCommand("set_auto_visitor_tts_enabled", isChecked ? "1" : "0", null, false);
        });

        btnToggleSearch.setOnClickListener(v -> {
            if (!filtersExpanded) {
                setFiltersExpanded(true);
                uiPrefs.edit().putBoolean("filters_expanded", true).apply();
            }
            if (searchView.getVisibility() == View.VISIBLE) {
                searchView.setQuery("", false);
                searchView.setVisibility(View.GONE);
                currentQuery = "";
                if (adapter != null) adapter.applyFilters(currentQuery, selectedTimeFilter, selectedLabel);
            } else {
                searchView.setVisibility(View.VISIBLE);
                searchView.requestFocus();
            }
            updateFilterSummary();
        });

        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) { return false; }
            @Override
            public boolean onQueryTextChange(String newText) {
                currentQuery = newText != null ? newText : "";
                if (adapter != null) adapter.applyFilters(currentQuery, selectedTimeFilter, selectedLabel);
                updateFilterSummary();
                return true;
            }
        });

        groupTimeFilter.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            if (checkedId == R.id.btnTime1h) selectedTimeFilter = ImageAdapter.TimeFilter.LAST_1H;
            else if (checkedId == R.id.btnTimeToday) selectedTimeFilter = ImageAdapter.TimeFilter.TODAY;
            else if (checkedId == R.id.btnTime7d) selectedTimeFilter = ImageAdapter.TimeFilter.LAST_7D;
            else selectedTimeFilter = ImageAdapter.TimeFilter.ALL;
            if (adapter != null) adapter.applyFilters(currentQuery, selectedTimeFilter, selectedLabel);
            updateFilterSummary();
            updateStatusText(postList);
        });
        groupTimeFilter.check(R.id.btnTimeAll);

        groupLabelFilter.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            if (checkedId == R.id.btnFilterVisitor) selectedLabel = "visitor";
            else if (checkedId == R.id.btnFilterUnknown) selectedLabel = "unknown";
            else if (checkedId == R.id.btnFilterIntruder) selectedLabel = "intruder";
            else selectedLabel = "all";
            if (adapter != null) adapter.applyFilters(currentQuery, selectedTimeFilter, selectedLabel);
            updateFilterSummary();
            updateStatusText(postList);
        });
        groupLabelFilter.check(R.id.btnFilterAll);

        btnQuickTts.setOnClickListener(v -> showQuickTtsDialog());
        btnQuickSiren.setOnClickListener(v -> showQuickSirenDialog());
        btnQuickRegisterFriend.setOnClickListener(v -> showQuickRegisterFriendDialog());

        refreshPosts(false);
    }

    private void setFiltersExpanded(boolean expanded) {
        filtersExpanded = expanded;
        if (filterContent != null) {
            filterContent.setVisibility(expanded ? View.VISIBLE : View.GONE);
        }
        if (btnToggleFilters != null) {
            btnToggleFilters.setImageResource(expanded ? R.drawable.ic_expand_less_24 : R.drawable.ic_expand_more_24);
            btnToggleFilters.setContentDescription(expanded ? "필터 접기" : "필터 펼치기");
        }
        if (!expanded && searchView != null) {
            searchView.clearFocus();
            searchView.setVisibility(View.GONE);
        }
        updateFilterSummary();
    }

    private void updateFilterSummary() {
        if (tvFilterSummary == null) return;

        String labelSummary;
        if ("visitor".equals(selectedLabel)) labelSummary = "visitor";
        else if ("unknown".equals(selectedLabel)) labelSummary = "unknown";
        else if ("intruder".equals(selectedLabel)) labelSummary = "intruder";
        else labelSummary = "전체";

        String timeSummary;
        if (selectedTimeFilter == ImageAdapter.TimeFilter.LAST_1H) timeSummary = "1시간";
        else if (selectedTimeFilter == ImageAdapter.TimeFilter.TODAY) timeSummary = "오늘";
        else if (selectedTimeFilter == ImageAdapter.TimeFilter.LAST_7D) timeSummary = "7일";
        else timeSummary = "전체";

        String query = currentQuery != null ? currentQuery.trim() : "";
        String summary = labelSummary + " · " + timeSummary;
        if (!query.isEmpty()) {
            summary = summary + " · \"" + query + "\"";
        }
        tvFilterSummary.setText(summary);
    }

    // 동기화 버튼
    public void onClickDownload(View v) {
        refreshPosts(true, true);
    }

    private void refreshPosts(boolean showToast) {
        refreshPosts(showToast, false);
    }

    private void refreshPosts(boolean showToast, boolean force) {
        if (taskDownload != null && taskDownload.getStatus() == AsyncTask.Status.RUNNING) {
            if (!force) return;
            taskDownload.cancel(true);
        }
        taskDownload = new CloadImage();
        Uri.Builder builder = Uri.parse(apiBaseUrl + "/api_root/Post/").buildUpon();
        if (edgeId != null && !edgeId.isEmpty()) {
            builder.appendQueryParameter("edge_id", edgeId);
        }
        taskDownload.execute(builder.build().toString());
        lastRefreshMs = System.currentTimeMillis();
        if (showToast) {
            Toast.makeText(getApplicationContext(), "Download", Toast.LENGTH_SHORT).show();
        }
    }

    // 업로드 버튼
    public void onClickUpload(View v) {
        Intent intent = new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        startActivityForResult(intent, PICK_IMAGE_REQUEST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_IMAGE_REQUEST && resultCode == Activity.RESULT_OK && data != null) {
            imageUri = data.getData();
            if (imageUri != null) showUploadDialog();
        }
    }

    private void showUploadDialog() {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_upload, null);
        EditText edtTitle = dialogView.findViewById(R.id.edtTitle);
        EditText edtText = dialogView.findViewById(R.id.edtText);
        Button btnCancel = dialogView.findViewById(R.id.btnCancel);
        Button btnUpload = dialogView.findViewById(R.id.btnUpload);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .create();
        dialog.show();

        btnCancel.setOnClickListener(v -> dialog.dismiss());
        btnUpload.setOnClickListener(v -> {
            String title = edtTitle.getText() != null ? edtTitle.getText().toString().trim() : "";
            String text = edtText.getText() != null ? edtText.getText().toString().trim() : "";
            if (title.isEmpty()) {
                Toast.makeText(this, "제목을 입력하세요.", Toast.LENGTH_SHORT).show();
                return;
            }
            dialog.dismiss();
            uploadImageToServer(imageUri, title, text);
        });
    }

    private void uploadImageToServer(Uri uri, String title, String text) {
        new Thread(() -> {
            try {
                String serverUrl = apiBaseUrl + "/api_root/Post/";

                String boundary = "*****" + System.currentTimeMillis() + "*****";
                HttpURLConnection conn = (HttpURLConnection) new URL(serverUrl).openConnection();
                conn.setDoOutput(true);
                conn.setUseCaches(false);
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Authorization", "Token " + token);
                conn.setRequestProperty("Connection", "Keep-Alive");
                conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

                DataOutputStream dos = new DataOutputStream(conn.getOutputStream());

                dos.writeBytes("--" + boundary + "\r\n");
                dos.writeBytes("Content-Disposition: form-data; name=\"title\"\r\n\r\n" + title + "\r\n");
                dos.writeBytes("--" + boundary + "\r\n");
                dos.writeBytes("Content-Disposition: form-data; name=\"text\"\r\n\r\n" + text + "\r\n");
                dos.writeBytes("--" + boundary + "\r\n");
                dos.writeBytes("Content-Disposition: form-data; name=\"label\"\r\n\r\nunknown\r\n");
                dos.writeBytes("--" + boundary + "\r\n");
                dos.writeBytes("Content-Disposition: form-data; name=\"edge_id\"\r\n\r\n" + edgeId + "\r\n");
                dos.writeBytes("--" + boundary + "\r\n");
                dos.writeBytes("Content-Disposition: form-data; name=\"image\"; filename=\"upload.jpg\"\r\n");
                dos.writeBytes("Content-Type: image/jpeg\r\n\r\n");

                InputStream inputStream = getContentResolver().openInputStream(uri);
                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = inputStream.read(buffer)) != -1)
                    dos.write(buffer, 0, bytesRead);
                inputStream.close();

                dos.writeBytes("\r\n--" + boundary + "--\r\n");
                dos.flush(); dos.close();

                int responseCode = conn.getResponseCode();
                Log.d("UPLOAD", "Response Code: " + responseCode);

                runOnUiThread(() -> {
                    if (responseCode == 201 || responseCode == 200) {
                        Toast.makeText(MainActivity.this, "업로드 성공!", Toast.LENGTH_SHORT).show();
                        onClickDownload(null);
                    } else {
                        Toast.makeText(MainActivity.this, "업로드 실패 (" + responseCode + ")", Toast.LENGTH_SHORT).show();
                    }
                });

            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();
    }

    // 다운로드 (이미지 + 메타데이터)
    private class CloadImage extends AsyncTask<String, Integer, List<PostItem>> {
        private String parseError = null;
        private Integer httpStatus = null;
        @Override
        protected List<PostItem> doInBackground(String... urls) {
            List<PostItem> list = new ArrayList<>();
            try {
                String apiUrl = urls[0];
                URL urlAPI = new URL(apiUrl);
                HttpURLConnection conn = (HttpURLConnection) urlAPI.openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("Authorization", "Token " + token);
                int responseCode = conn.getResponseCode();
                httpStatus = responseCode;
                if (responseCode != HttpURLConnection.HTTP_OK) {
                    Log.e("DOWNLOAD", "Failed to download posts. HTTP " + responseCode);
                    if (responseCode == HttpURLConnection.HTTP_UNAUTHORIZED || responseCode == HttpURLConnection.HTTP_FORBIDDEN) {
                        parseError = "인증 실패 (토큰 확인 필요)";
                    } else {
                        parseError = "네트워크/서버 오류 (HTTP " + responseCode + ")";
                    }
                    return list;
                }
                BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder result = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) result.append(line);
                String resultStr = result.toString();
                Log.d("DOWNLOAD", "Response: " + resultStr);

                JSONArray aryJson = null;
                try {
                    String trimmed = resultStr.trim();
                    if (trimmed.startsWith("{")) {
                        JSONObject root = new JSONObject(resultStr);
                        if (root.has("results")) {
                            aryJson = root.getJSONArray("results");
                        } else {
                            // wrap single object into array
                            aryJson = new JSONArray();
                            aryJson.put(root);
                        }
                    } else {
                        aryJson = new JSONArray(resultStr);
                    }
                } catch (Exception je) {
                    // keep detailed info for UI/logging
                    Log.e("DOWNLOAD", "JSON parse error", je);
                    parseError = "서버 응답 파싱 실패";
                    return list;
                }

                for (int i = 0; i < aryJson.length(); i++) {
                    JSONObject p = aryJson.getJSONObject(i);
                    PostItem post = new PostItem();
                    post.id = p.getInt("id");
                    post.title = p.optString("title", "");
                    post.text = p.optString("text", "");
                    post.imageUrl = p.optString("image", "");
                    post.date = p.optString("published_date", "");
                    post.label = p.optString("label", "unknown");
                    post.personName = p.optString("person_name", "");
                    post.edgeId = p.optString("edge_id", "");
                    post.bboxX1 = !p.isNull("bbox_x1") ? p.optInt("bbox_x1", -1) : -1;
                    post.bboxY1 = !p.isNull("bbox_y1") ? p.optInt("bbox_y1", -1) : -1;
                    post.bboxX2 = !p.isNull("bbox_x2") ? p.optInt("bbox_x2", -1) : -1;
                    post.bboxY2 = !p.isNull("bbox_y2") ? p.optInt("bbox_y2", -1) : -1;
                    list.add(post);
                }
            } catch (Exception e) { e.printStackTrace(); }
            return list;
        }

        @Override
        protected void onPostExecute(List<PostItem> posts) {
            postList = posts;
            if (adapter == null) {
                adapter = new ImageAdapter(MainActivity.this, postList, () -> refreshPosts(false, true));
                recyclerView.setAdapter(adapter);
            } else {
                adapter.setPosts(postList);
            }
            adapter.applyFilters(currentQuery, selectedTimeFilter, selectedLabel);
            updateHeaderStats(postList);
            if (parseError != null && posts.isEmpty()) {
                textView.setText(parseError);
            } else {
                updateStatusText(postList);
            }
            int maxId = 0;
            for (PostItem p : posts) {
                if (p != null && p.id > maxId) maxId = p.id;
            }
            if (maxId > 0) {
                lastKnownLatestId = maxId;
                getSharedPreferences("notify", MODE_PRIVATE)
                        .edit()
                        .putInt("lastLatestId", maxId)
                        .apply();
            }
            if (parseError != null) {
                Toast.makeText(MainActivity.this, parseError, Toast.LENGTH_LONG).show();
            }
        }
    }

    private void updateHeaderStats(List<PostItem> posts) {
        int intruderCount = 0;
        int unknownCount = 0;
        int visitorCount = 0;
        Date latest = null;

        for (PostItem p : posts) {
            if (p == null) continue;
            String label = p.label != null ? p.label.toLowerCase(java.util.Locale.getDefault()) : "unknown";
            if ("intruder".equals(label)) intruderCount++;
            else if ("visitor".equals(label)) visitorCount++;
            else if ("unknown".equals(label)) unknownCount++;

            Date d = TimeUtils.parseIsoDate(p.date);
            if (d != null && (latest == null || d.after(latest))) latest = d;
        }

        tvCountIntruder.setText(String.valueOf(intruderCount));
        tvCountUnknown.setText(String.valueOf(unknownCount));
        tvCountVisitor.setText(String.valueOf(visitorCount));

        if (latest != null) {
            tvLastDetected.setText("마지막 감지: " + TimeUtils.toRelativeTime(latest));
        } else {
            tvLastDetected.setText("마지막 감지: -");
        }
    }

    private void updateStatusText(List<PostItem> posts) {
        int intruderCount = 0;
        int unknownCount = 0;
        int visitorCount = 0;

        for (PostItem p : posts) {
            if (p == null) continue;
            String label = p.label != null ? p.label.toLowerCase(java.util.Locale.getDefault()) : "unknown";
            if ("intruder".equals(label)) intruderCount++;
            else if ("visitor".equals(label)) visitorCount++;
            else if ("unknown".equals(label)) unknownCount++;
        }

        String prefix = isAwayMode ? "외출 모드 · " : "";
        if (intruderCount > 0) {
            textView.setText(prefix + "침입 의심 " + intruderCount + "건 감지됨");
        } else if (unknownCount > 0) {
            textView.setText(prefix + "미확인 인물 " + unknownCount + "건 감지됨");
        } else if (visitorCount > 0) {
            textView.setText(prefix + "방문자 " + visitorCount + "건 감지됨");
        } else {
            textView.setText(prefix + "최근 감지 없음");
        }
    }

    private void showQuickTtsDialog() {
        EditText input = new EditText(this);
        input.setHint("예: 잠시만 기다려 주세요.");
        input.setText("잠시만 기다려 주세요.");

        new AlertDialog.Builder(this)
                .setTitle("TTS 보내기")
                .setMessage("Edge 스피커로 안내 멘트를 재생합니다.")
                .setView(input)
                .setPositiveButton("전송", (dialog, which) -> {
                    String text = input.getText().toString().trim();
                    if (text.isEmpty()) {
                        Toast.makeText(this, "멘트를 입력하세요.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    queueEdgeCommand("play_tts", text, null, true);
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showQuickSirenDialog() {
        new AlertDialog.Builder(this)
                .setTitle("사이렌 실행")
                .setMessage("Edge에서 경고음을 재생합니다. 실행할까요?")
                .setPositiveButton("실행", (dialog, which) -> queueEdgeCommand("intruder_alert", null, null, true))
                .setNegativeButton("취소", null)
                .show();
    }

    private void showQuickRegisterFriendDialog() {
        EditText input = new EditText(this);
        input.setHint("지인 이름 (예: 홍길동)");

        new AlertDialog.Builder(this)
                .setTitle("지인 등록")
                .setMessage("Edge에 마지막으로 감지된 미확인 얼굴을 지인으로 등록합니다.")
                .setView(input)
                .setPositiveButton("등록", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, "이름을 입력하세요.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    queueEdgeCommand("register_friend", name, null, true);
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void queueEdgeCommand(String action, String text, Integer postId, boolean showToast) {
        if (apiBaseUrl == null || apiBaseUrl.isEmpty()) return;
        if (token == null || token.isEmpty() || "REPLACE_WITH_SERVER_TOKEN".equals(token)) {
            if (showToast) Toast.makeText(this, "SERVER_TOKEN 설정이 필요합니다.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (edgeId == null || edgeId.isEmpty()) {
            if (showToast) Toast.makeText(this, "EDGE_ID 설정이 필요합니다.", Toast.LENGTH_SHORT).show();
            return;
        }

        new Thread(() -> {
            try {
                JSONObject cmd = new JSONObject();
                cmd.put("edge_id", edgeId);
                cmd.put("action", action);
                if (postId != null) cmd.put("post", postId);
                if (text != null && !text.isEmpty()) cmd.put("text", text);
                cmd.put("volume", 90);

                URL url = new URL(apiBaseUrl + "/api_root/command/");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Authorization", "Token " + token);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                try (java.io.OutputStream os = conn.getOutputStream()) {
                    os.write(cmd.toString().getBytes("UTF-8"));
                }

                int code = conn.getResponseCode();
                runOnUiThread(() -> {
                    if (!showToast) return;
                    if (code >= 200 && code < 300) {
                        Toast.makeText(this, "명령 전송됨: " + action, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "명령 전송 실패 (" + code + ")", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (showToast) Toast.makeText(this, "명령 전송 실패: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
            }
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        long now = System.currentTimeMillis();
        if (now - lastRefreshMs > AUTO_REFRESH_COOLDOWN_MS) {
            refreshPosts(false);
        }
        startLatestIdWatcher();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopLatestIdWatcher();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;

        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;

        NotificationChannel channel = new NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "감지/새 게시물 알림",
                NotificationManager.IMPORTANCE_HIGH
        );
        channel.setDescription("새로운 감지 이미지/게시물 알림");
        manager.createNotificationChannel(channel);
    }

    private void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) return;

        ActivityCompat.requestPermissions(
                this,
                new String[]{Manifest.permission.POST_NOTIFICATIONS},
                REQ_POST_NOTIFICATIONS
        );
    }

    private boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true;
        return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private PostItem fetchPostById(int postId) {
        try {
            URL url = new URL(apiBaseUrl + "/api_root/Post/" + postId + "/");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5_000);
            conn.setReadTimeout(5_000);
            conn.setRequestProperty("Authorization", "Token " + token);

            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w("POST_DETAIL", "HTTP " + code + " (id=" + postId + ")");
                return null;
            }

            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            JSONObject obj = new JSONObject(sb.toString());

            PostItem post = new PostItem();
            post.id = obj.optInt("id", postId);
            post.title = obj.optString("title", "");
            post.text = obj.optString("text", "");
            post.imageUrl = obj.optString("image", "");
            post.date = obj.optString("published_date", obj.optString("created_date", ""));
            post.label = obj.optString("label", "unknown");
            post.personName = obj.optString("person_name", "");
            post.edgeId = obj.optString("edge_id", "");
            post.bboxX1 = !obj.isNull("bbox_x1") ? obj.optInt("bbox_x1", -1) : -1;
            post.bboxY1 = !obj.isNull("bbox_y1") ? obj.optInt("bbox_y1", -1) : -1;
            post.bboxX2 = !obj.isNull("bbox_x2") ? obj.optInt("bbox_x2", -1) : -1;
            post.bboxY2 = !obj.isNull("bbox_y2") ? obj.optInt("bbox_y2", -1) : -1;
            return post;
        } catch (Exception e) {
            Log.w("POST_DETAIL", "fetch error (id=" + postId + ")", e);
            return null;
        }
    }

    private String formatNotifyTitle(PostItem post) {
        if (post == null) return "새 게시물 등록";
        String person = post.personName != null ? post.personName.trim() : "";
        if (!person.isEmpty()) return person + " 감지";
        String label = post.label != null ? post.label.trim().toLowerCase(java.util.Locale.getDefault()) : "";
        switch (label) {
            case "intruder":
                return "침입자 감지";
            case "visitor":
                return "방문자 감지";
            case "friend":
                return "지인 감지";
            case "unknown":
                return "미확인 인물 감지";
            default:
                return "새 게시물 등록";
        }
    }

    private String formatNotifyText(PostItem post) {
        if (post == null) return "새로운 게시물이 등록되었습니다. 눌러서 확인하세요.";
        String person = post.personName != null ? post.personName.trim() : "";
        if (!person.isEmpty()) return person + " 감지됨. 눌러서 확인하세요.";
        String label = post.label != null ? post.label.trim().toLowerCase(java.util.Locale.getDefault()) : "";
        switch (label) {
            case "intruder":
                return "침입자 의심 상황입니다. 즉시 확인하세요.";
            case "visitor":
                return "방문자가 감지되었습니다. 눌러서 확인하세요.";
            case "friend":
                return "지인이 감지되었습니다. 눌러서 확인하세요.";
            case "unknown":
                return "미확인 인물이 감지되었습니다. 눌러서 확인하세요.";
            default:
                return "새로운 게시물이 등록되었습니다. 눌러서 확인하세요.";
        }
    }

    private void maybeNotifyNewPost(int latestId, PostItem post) {
        if (latestId <= 0) return;
        if (latestId <= lastNotifiedLatestId) return;
        if (!hasNotificationPermission()) return;

        Intent openDetail = new Intent(this, FullscreenImageActivity.class);
        openDetail.putExtra("postId", latestId);
        String effectiveEdgeId = edgeId;
        if (post != null) {
            openDetail.putExtra("imageUrl", post.imageUrl);
            openDetail.putExtra("title", post.title);
            openDetail.putExtra("date", post.date);
            openDetail.putExtra("label", post.label);
            openDetail.putExtra("personName", post.personName);
            openDetail.putExtra("bboxX1", post.bboxX1);
            openDetail.putExtra("bboxY1", post.bboxY1);
            openDetail.putExtra("bboxX2", post.bboxX2);
            openDetail.putExtra("bboxY2", post.bboxY2);
            if (post.edgeId != null && !post.edgeId.isEmpty()) effectiveEdgeId = post.edgeId;
        }
        if (effectiveEdgeId != null && !effectiveEdgeId.isEmpty()) {
            openDetail.putExtra("edgeId", effectiveEdgeId);
        }

        TaskStackBuilder stackBuilder = TaskStackBuilder.create(this);
        stackBuilder.addNextIntent(new Intent(this, MainActivity.class));
        stackBuilder.addNextIntent(openDetail);
        PendingIntent pendingIntent = stackBuilder.getPendingIntent(
                latestId,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(formatNotifyTitle(post))
                .setContentText(formatNotifyText(post))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_ALL)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true);

        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID_NEW_POST, builder.build());

        lastNotifiedLatestId = latestId;
        getSharedPreferences("notify", MODE_PRIVATE)
                .edit()
                .putInt("lastNotifiedLatestId", latestId)
                .apply();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_POST_NOTIFICATIONS) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) return;

        Toast.makeText(this, "알림 권한이 없어 새 글 알림을 받을 수 없습니다.", Toast.LENGTH_LONG).show();
    }

    private void startLatestIdWatcher() {
        if (latestIdRunnable != null) return;
        latestIdRunnable = new Runnable() {
            @Override
            public void run() {
                pollLatestIdOnce();
                latestIdHandler.postDelayed(this, LATEST_ID_POLL_INTERVAL_MS);
            }
        };
        latestIdHandler.post(latestIdRunnable);
    }

    private void stopLatestIdWatcher() {
        if (latestIdRunnable != null) {
            latestIdHandler.removeCallbacks(latestIdRunnable);
            latestIdRunnable = null;
        }
    }

    private void pollLatestIdOnce() {
        if (apiBaseUrl == null || apiBaseUrl.isEmpty()) return;
        if (token == null || token.isEmpty() || "REPLACE_WITH_SERVER_TOKEN".equals(token)) return;
        if (taskDownload != null && taskDownload.getStatus() == AsyncTask.Status.RUNNING) return;

        AsyncTask.execute(() -> {
            Integer latestId = fetchLatestPostId();
            if (latestId == null) return;
            if (latestId > lastKnownLatestId) {
                PostItem post = fetchPostById(latestId);
                runOnUiThread(() -> {
                    maybeNotifyNewPost(latestId, post);
                    refreshPosts(false, false);
                });
            }
        });
    }

    private Integer fetchLatestPostId() {
        try {
            Uri.Builder builder = Uri.parse(apiBaseUrl + "/api_root/Post/latest_id/").buildUpon();
            if (edgeId != null && !edgeId.isEmpty()) {
                builder.appendQueryParameter("edge_id", edgeId);
            }
            String urlStr = builder.build().toString();

            HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5_000);
            conn.setReadTimeout(5_000);
            conn.setRequestProperty("Authorization", "Token " + token);

            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w("LATEST_ID", "HTTP " + code);
                return null;
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            JSONObject obj = new JSONObject(sb.toString());
            return obj.optInt("latest_id", 0);
        } catch (Exception e) {
            Log.w("LATEST_ID", "poll error", e);
            return null;
        }
    }
}
