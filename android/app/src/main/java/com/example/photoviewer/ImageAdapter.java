package com.example.photoviewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.google.android.material.button.MaterialButton;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

public class ImageAdapter extends RecyclerView.Adapter<ImageAdapter.ViewHolder> {
    private static final Pattern CONF_PATTERN = Pattern.compile("([0-9]*\\.?[0-9]+)");

    public enum TimeFilter {
        ALL,
        LAST_1H,
        TODAY,
        LAST_7D
    }

    private final Context context;
    private final String baseUrl = ApiConfig.getBaseUrl();
    private final String token = ApiConfig.getToken();
    private final String edgeId = ApiConfig.getEdgeId();
    private final Runnable refreshCallback;
    private List<PostItem> postList;
    private List<PostItem> filteredList;  // 검색/필터용
    private String query = "";
    private TimeFilter timeFilter = TimeFilter.ALL;
    private String labelFilter = "all";

    public ImageAdapter(Context context, List<PostItem> postList, Runnable refreshCallback) {
        this.context = context;
        this.refreshCallback = refreshCallback;
        this.postList = new ArrayList<>(postList);
        this.filteredList = new ArrayList<>(postList);
    }

    public void setPosts(List<PostItem> posts) {
        this.postList = new ArrayList<>(posts);
        applyFilters(this.query, this.timeFilter, this.labelFilter);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        ImageView imageView;
        TextView txtTitle, txtDate, txtLabel, txtTime, txtPerson, txtEdge;
        MaterialButton btnActionDetail, btnActionVisitor, btnActionIntruder;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            imageView = itemView.findViewById(R.id.imageView);
            txtTitle = itemView.findViewById(R.id.txtTitle);
            txtDate = itemView.findViewById(R.id.txtDate);
            txtLabel = itemView.findViewById(R.id.txtLabel);
            txtTime = itemView.findViewById(R.id.txtTime);
            txtPerson = itemView.findViewById(R.id.txtPerson);
            txtEdge = itemView.findViewById(R.id.txtEdge);
            btnActionDetail = itemView.findViewById(R.id.btnActionDetail);
            btnActionVisitor = itemView.findViewById(R.id.btnActionVisitor);
            btnActionIntruder = itemView.findViewById(R.id.btnActionIntruder);
        }
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_post, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        PostItem post = filteredList.get(position);

        Date detectedAt = TimeUtils.parseIsoDate(post.date);
        holder.txtTitle.setText(formatEventTitle(post));
        holder.txtDate.setText(TimeUtils.formatDateTime(detectedAt));
        holder.txtTime.setText(TimeUtils.toRelativeTime(detectedAt));

        String label = post.label != null ? post.label.toLowerCase(Locale.getDefault()) : "unknown";
        holder.txtLabel.setText(label.toUpperCase(Locale.getDefault()));
        if ("intruder".equals(label)) holder.txtLabel.setBackgroundResource(R.drawable.bg_chip_intruder);
        else if ("visitor".equals(label)) holder.txtLabel.setBackgroundResource(R.drawable.bg_chip_visitor);
        else if ("friend".equals(label) || "owner".equals(label)) holder.txtLabel.setBackgroundResource(R.drawable.bg_chip_friend);
        else holder.txtLabel.setBackgroundResource(R.drawable.bg_chip_unknown);

        holder.txtPerson.setText(post.personName != null && !post.personName.isEmpty() ? post.personName : "unknown");
        holder.txtEdge.setText(post.edgeId != null && !post.edgeId.isEmpty() ? post.edgeId : edgeId);

        // 이미지 로드 (Glide)
        Glide.with(context)
                .load(post.imageUrl)
                .placeholder(R.drawable.ic_launcher_foreground)
                .error(R.drawable.ic_launcher_foreground)
                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                .into(holder.imageView);

        View.OnClickListener openDetail = v -> openFullscreen(post);
        holder.imageView.setOnClickListener(openDetail);
        holder.btnActionDetail.setOnClickListener(openDetail);
        holder.itemView.setOnClickListener(openDetail);

        holder.btnActionVisitor.setEnabled(!"visitor".equals(label));
        holder.btnActionIntruder.setEnabled(!"intruder".equals(label));

        holder.btnActionVisitor.setOnClickListener(v -> showVisitorTtsDialog(post));
        holder.btnActionIntruder.setOnClickListener(v -> confirmIntruder(post));

        holder.itemView.setOnLongClickListener(v -> {
            new AlertDialog.Builder(context)
                    .setTitle("삭제 확인")
                    .setMessage("이 게시물을 삭제하시겠습니까?")
                    .setPositiveButton("삭제", (dialog, which) -> deletePost(post.id, holder.getAdapterPosition()))
                    .setNegativeButton("취소", null)
                    .show();
            return true;
        });
    }

    private String formatEventTitle(PostItem post) {
        String label = post.label != null ? post.label.toLowerCase(Locale.getDefault()) : "unknown";
        String person = post.personName != null ? post.personName.trim() : "";
        Integer conf = parseConfidencePercent(post);

        String base;
        if (!person.isEmpty()) {
            if ("owner".equals(label)) base = "집주인 감지";
            else base = person + " 감지";
        } else if ("intruder".equals(label)) {
            base = "침입자 의심";
        } else if ("visitor".equals(label)) {
            base = "방문자 감지";
        } else if ("unknown".equals(label)) {
            base = "미확인 인물 감지";
        } else {
            base = "감지 이벤트";
        }

        if (conf != null) return base + " (" + conf + "%)";
        return base;
    }

    private Integer parseConfidencePercent(PostItem post) {
        if (post == null || post.text == null) return null;
        Matcher m = CONF_PATTERN.matcher(post.text);
        if (!m.find()) return null;
        try {
            double v = Double.parseDouble(m.group(1));
            if (v <= 1.0) v *= 100.0;
            int pct = (int) Math.round(v);
            if (pct < 0 || pct > 100) return null;
            return pct;
        } catch (Exception e) {
            return null;
        }
    }

    private void openFullscreen(PostItem post) {
        Intent intent = new Intent(context, FullscreenImageActivity.class);
        intent.putExtra("imageUrl", post.imageUrl);
        intent.putExtra("title", post.title);
        intent.putExtra("date", post.date);
        intent.putExtra("postId", post.id);
        intent.putExtra("label", post.label);
        intent.putExtra("personName", post.personName);
        intent.putExtra("edgeId", post.edgeId != null && !post.edgeId.isEmpty() ? post.edgeId : edgeId);
        intent.putExtra("bboxX1", post.bboxX1);
        intent.putExtra("bboxY1", post.bboxY1);
        intent.putExtra("bboxX2", post.bboxX2);
        intent.putExtra("bboxY2", post.bboxY2);
        context.startActivity(intent);
    }

    private void showVisitorTtsDialog(PostItem post) {
        android.widget.EditText input = new android.widget.EditText(context);
        input.setHint("예: 잠시만 기다려 주세요.");
        input.setText("잠시만 기다려 주세요.");

        new AlertDialog.Builder(context)
                .setTitle("방문자 응대 (TTS)")
                .setMessage("라벨을 visitor로 변경하고, Edge에서 안내 멘트를 재생합니다.")
                .setView(input)
                .setPositiveButton("전송", (dialog, which) -> {
                    String tts = input.getText().toString().trim();
                    if (tts.isEmpty()) {
                        Toast.makeText(context, "멘트를 입력하세요.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    updateLabelAndCommand(post, "visitor", tts, "play_tts");
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void confirmIntruder(PostItem post) {
        new AlertDialog.Builder(context)
                .setTitle("침입 의심")
                .setMessage("라벨을 intruder로 변경하고, Edge에서 사이렌을 실행합니다. 진행할까요?")
                .setPositiveButton("실행", (dialog, which) -> updateLabelAndCommand(post, "intruder", null, "intruder_alert"))
                .setNegativeButton("취소", null)
                .show();
    }

    private void updateLabelAndCommand(PostItem post, String newLabel, String commandText, String commandAction) {
        new Thread(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("label", newLabel);
                payload.put("edge_id", post.edgeId != null && !post.edgeId.isEmpty() ? post.edgeId : edgeId);

                URL url = new URL(baseUrl + "/api_root/Post/" + post.id + "/");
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
                if (code < 200 || code >= 300) {
                    ((Activity) context).runOnUiThread(() ->
                            Toast.makeText(context, "업데이트 실패 (" + code + ")", Toast.LENGTH_SHORT).show());
                    return;
                }

                boolean cmdOk = queueCommand(post, commandAction, commandText);
                ((Activity) context).runOnUiThread(() -> {
                    post.label = newLabel;
                    notifyDataSetChanged();
                    Toast.makeText(context, cmdOk ? "처리 완료" : "라벨 변경 완료 (명령 실패)", Toast.LENGTH_SHORT).show();
                    if (refreshCallback != null) refreshCallback.run();
                });
            } catch (Exception e) {
                ((Activity) context).runOnUiThread(() ->
                        Toast.makeText(context, "에러: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private boolean queueCommand(PostItem post, String action, String text) {
        try {
            JSONObject cmd = new JSONObject();
            cmd.put("edge_id", post.edgeId != null && !post.edgeId.isEmpty() ? post.edgeId : edgeId);
            cmd.put("post", post.id);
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
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        }
    }

    private void deletePost(int id, int position) {
        new Thread(() -> {
            try {
                URL url = new URL(baseUrl + "/api_root/Post/" + id + "/");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("DELETE");
                conn.setRequestProperty("Authorization", "Token " + token);
                conn.connect();

                int responseCode = conn.getResponseCode();
                ((Activity) context).runOnUiThread(() -> {
                    if (responseCode == 204) {
                        Toast.makeText(context, "삭제 완료", Toast.LENGTH_SHORT).show();
                        // 원본과 필터 리스트 모두 제거
                        List<PostItem> keep = new ArrayList<>();
                        for (PostItem p : postList) {
                            if (p.id != id) keep.add(p);
                        }
                        postList = keep;
                        filteredList.remove(position);
                        notifyItemRemoved(position);
                    } else {
                        Toast.makeText(context, "삭제 실패 (" + responseCode + ")", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Exception e) {
                ((Activity) context).runOnUiThread(() ->
                        Toast.makeText(context, "에러 발생: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    @Override
    public int getItemCount() {
        return filteredList.size();
    }

    // 통합 필터 적용 (검색, 날짜, 라벨)
    public void applyFilters(String query, TimeFilter timeFilter, String labelFilter) {
        this.query = query != null ? query.toLowerCase(Locale.getDefault()) : "";
        this.timeFilter = timeFilter != null ? timeFilter : TimeFilter.ALL;
        this.labelFilter = labelFilter != null ? labelFilter : "all";

        filteredList.clear();
        for (PostItem p : postList) {
            if (!this.query.isEmpty() && (p.title == null || !p.title.toLowerCase(Locale.getDefault()).contains(this.query))) {
                continue;
            }
            if (!matchesTimeFilter(p)) continue;
            if ("visitor".equalsIgnoreCase(this.labelFilter) && (p.label == null || !p.label.equalsIgnoreCase("visitor"))) {
                continue;
            }
            if ("unknown".equalsIgnoreCase(this.labelFilter) && (p.label == null || !p.label.equalsIgnoreCase("unknown"))) {
                continue;
            }
            if ("intruder".equalsIgnoreCase(this.labelFilter) && (p.label == null || !p.label.equalsIgnoreCase("intruder"))) {
                continue;
            }
            filteredList.add(p);
        }
        sortByDateDesc(filteredList);
        notifyDataSetChanged();
    }

    private boolean matchesTimeFilter(PostItem post) {
        if (timeFilter == TimeFilter.ALL) return true;
        Date d = TimeUtils.parseIsoDate(post.date);
        if (d == null) return false;

        long now = System.currentTimeMillis();
        switch (timeFilter) {
            case LAST_1H:
                return d.getTime() >= now - 60L * 60L * 1000L;
            case LAST_7D:
                return d.getTime() >= now - 7L * 24L * 60L * 60L * 1000L;
            case TODAY:
                Calendar calNow = Calendar.getInstance();
                Calendar calPost = Calendar.getInstance();
                calPost.setTime(d);
                return calNow.get(Calendar.YEAR) == calPost.get(Calendar.YEAR)
                        && calNow.get(Calendar.DAY_OF_YEAR) == calPost.get(Calendar.DAY_OF_YEAR);
            default:
                return true;
        }
    }

    private void sortByDateDesc(List<PostItem> list) {
        list.sort((a, b) -> {
            Date da = parseDate(a.date);
            Date db = parseDate(b.date);
            if (da == null || db == null) return 0;
            return Long.compare(db.getTime(), da.getTime());
        });
    }

    private Date parseDate(String s) {
        try {
            if (s == null || s.length() < 19) return null;
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault());
            return sdf.parse(s.substring(0, 19));
        } catch (Exception e) {
            return null;
        }
    }

    private String extractDate(String s) {
        if (s == null || s.length() < 10) return "";
        return s.substring(0, 10);
    }
}
