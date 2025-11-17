package com.example.photoviewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class ImageAdapter extends RecyclerView.Adapter<ImageAdapter.ViewHolder> {

    private final Context context;
    // Use PythonAnywhere deployment domain
    private final String siteUrl = "https://0501kdh7.pythonanywhere.com";
    // NOTE: replace this token with a valid token for the PythonAnywhere server
    private final String token = "REPLACE_WITH_SERVER_TOKEN";
    private List<PostItem> postList;
    private List<PostItem> filteredList;  // 검색용

    public ImageAdapter(Context context, List<PostItem> postList) {
        this.context = context;
        this.postList = new ArrayList<>(postList);
        this.filteredList = new ArrayList<>(postList);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        ImageView imageView;
        TextView txtTitle, txtDate;
        Button btnDelete;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            imageView = itemView.findViewById(R.id.imageView);
            txtTitle = itemView.findViewById(R.id.txtTitle);
            txtDate = itemView.findViewById(R.id.txtDate);
            btnDelete = itemView.findViewById(R.id.btnDelete);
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

        holder.txtTitle.setText(post.title);
        holder.txtDate.setText(post.date);

        // 이미지 로드
        new Thread(() -> {
            try {
                URL url = new URL(post.imageUrl);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                InputStream inputStream = conn.getInputStream();
                Bitmap bitmap = android.graphics.BitmapFactory.decodeStream(inputStream);
                inputStream.close();
                holder.imageView.post(() -> holder.imageView.setImageBitmap(bitmap));
            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();

        // 이미지 클릭 시 전체보기 (기능 2)
        holder.imageView.setOnClickListener(v -> {
            Intent intent = new Intent(context, FullscreenImageActivity.class);
            intent.putExtra("imageUrl", post.imageUrl);
            intent.putExtra("title", post.title);
            intent.putExtra("date", post.date);
            context.startActivity(intent);
        });

        // 삭제 버튼
        holder.btnDelete.setOnClickListener(v -> {
            new AlertDialog.Builder(context)
                    .setTitle("삭제 확인")
                    .setMessage("이 게시물을 삭제하시겠습니까?")
                    .setPositiveButton("삭제", (dialog, which) -> deletePost(post.id, holder.getAdapterPosition()))
                    .setNegativeButton("취소", null)
                    .show();
        });
    }

    private void deletePost(int id, int position) {
        new Thread(() -> {
            try {
                URL url = new URL(siteUrl + "/api_root/Post/" + id + "/");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("DELETE");
                conn.setRequestProperty("Authorization", "Token " + token);
                conn.connect();

                int responseCode = conn.getResponseCode();
                ((Activity) context).runOnUiThread(() -> {
                    if (responseCode == 204) {
                        Toast.makeText(context, "삭제 완료", Toast.LENGTH_SHORT).show();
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

    // 🔹 제목 검색 기능
    public void filter(String query) {
        query = query.toLowerCase();
        filteredList.clear();
        if (query.isEmpty()) {
            filteredList.addAll(postList);
        } else {
            for (PostItem p : postList) {
                if (p.title.toLowerCase().contains(query)) {
                    filteredList.add(p);
                }
            }
        }
        notifyDataSetChanged();
    }

    // 🔹 제목 정렬
    public void sortByTitle() {
        Collections.sort(filteredList, Comparator.comparing(p -> p.title.toLowerCase()));
        notifyDataSetChanged();
    }

    // 🔹 날짜 정렬
    public void sortByDate() {
        Collections.sort(filteredList, (a, b) -> b.date.compareTo(a.date)); // 최신순
        notifyDataSetChanged();
    }

    // 🔹 기능 1: 객체 종류 필터 (예: person, car)
    public void filterByObject(String object) {
        filteredList.clear();
        if (object == null) {
            filteredList.addAll(postList);
        } else {
            for (PostItem p : postList) {
                if (p.title.toLowerCase().contains(object.toLowerCase())) {
                    filteredList.add(p);
                }
            }
        }
        notifyDataSetChanged();
    }

    // 🔹 기능 1: 날짜 필터 (전체, 오늘, 최근 7일)
    public void filterByDate(String dateFilter) {
        filteredList.clear();
        long now = System.currentTimeMillis();
        long oneDayMs = 24 * 60 * 60 * 1000;

        if ("전체".equals(dateFilter)) {
            filteredList.addAll(postList);
        } else if ("오늘".equals(dateFilter)) {
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());
            for (PostItem p : postList) {
                if (p.date.contains(today)) {
                    filteredList.add(p);
                }
            }
        } else if ("최근 7일".equals(dateFilter)) {
            for (PostItem p : postList) {
                try {
                    SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault());
                    Date postDate = sdf.parse(p.date.substring(0, 19));
                    if (postDate != null && (now - postDate.getTime()) < 7 * oneDayMs) {
                        filteredList.add(p);
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
        notifyDataSetChanged();
    }

    // 🔹 기능 1: 객체 목록 추출 (Spinner에 표시하기 위함)
    public Set<String> getObjectTypes() {
        Set<String> objects = new HashSet<>();
        for (PostItem p : postList) {
            objects.add(p.title);
        }
        return objects;
    }
}
