package com.example.photoviewer;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 🔹 기능 2: YOLO 감지 이미지 전체 화면 보기
 * 
 * 목록에서 감지 이미지를 클릭하면 전체 화면으로 크게 볼 수 있는 Activity.
 * 감지된 객체명(text 필드)을 하단에 표시한다.
 */
public class FullscreenImageActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_fullscreen_image);

        ImageView imageView = findViewById(R.id.fullscreenImageView);
        TextView titleView = findViewById(R.id.fullscreenTitle);
        TextView dateView = findViewById(R.id.fullscreenDate);

        // Intent에서 데이터 받기
        Intent intent = getIntent();
        String imageUrl = intent.getStringExtra("imageUrl");
        String title = intent.getStringExtra("title");
        String date = intent.getStringExtra("date");

        // 제목과 날짜 표시
        if (title != null) titleView.setText("감지 객체: " + title);
        if (date != null) dateView.setText("감지 시간: " + date);

        // 이미지 로드 (별도 스레드)
        new Thread(() -> {
            try {
                URL url = new URL(imageUrl);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                InputStream inputStream = conn.getInputStream();
                Bitmap bitmap = BitmapFactory.decodeStream(inputStream);
                inputStream.close();

                // UI 스레드에서 이미지 설정
                imageView.post(() -> imageView.setImageBitmap(bitmap));
            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();
    }
}
