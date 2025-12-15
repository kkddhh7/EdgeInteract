from django.conf import settings
from django.db import models
from django.utils import timezone


LABEL_CHOICES = [
    ("unknown", "Unknown"),
    ("intruder", "Intruder"),
    ("visitor", "Visitor"),
    ("friend", "Friend"),
    ("owner", "Owner"),
]


class Post(models.Model):
    author = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE)
    title = models.CharField(max_length=200)
    text = models.TextField()
    created_date = models.DateTimeField(default=timezone.now)
    published_date = models.DateTimeField(blank=True, null=True)
    image = models.ImageField(upload_to="blog_image/%Y/%m/%d/", default="blog_image/default_error.jpg")
    label = models.CharField(max_length=20, choices=LABEL_CHOICES, default="unknown")
    person_name = models.CharField(max_length=120, blank=True)
    edge_id = models.CharField(max_length=100, blank=True, help_text="Edge device identifier (optional)")
    bbox_x1 = models.PositiveIntegerField(null=True, blank=True, help_text="Detected person bbox x1 (px)")
    bbox_y1 = models.PositiveIntegerField(null=True, blank=True, help_text="Detected person bbox y1 (px)")
    bbox_x2 = models.PositiveIntegerField(null=True, blank=True, help_text="Detected person bbox x2 (px)")
    bbox_y2 = models.PositiveIntegerField(null=True, blank=True, help_text="Detected person bbox y2 (px)")

    def publish(self):
        self.published_date = timezone.now()
        self.save()

    def __str__(self):
        return f"{self.title} ({self.label})"


class Command(models.Model):
    ACTION_CHOICES = [
        ("intruder_alert", "Intruder alert"),
        ("play_tts", "Play TTS"),
        ("register_friend", "Register friend"),
        ("set_welcome_enabled", "Set welcome enabled"),
        ("set_auto_visitor_tts_enabled", "Set auto visitor TTS enabled"),
    ]
    STATUS_CHOICES = [
        ("pending", "Pending"),
        ("sent", "Sent to edge"),
        ("done", "Completed"),
    ]

    edge_id = models.CharField(max_length=100)
    post = models.ForeignKey(Post, on_delete=models.SET_NULL, null=True, blank=True, related_name="commands")
    action = models.CharField(max_length=50, choices=ACTION_CHOICES)
    text = models.TextField(blank=True)
    volume = models.PositiveIntegerField(default=90)
    status = models.CharField(max_length=20, choices=STATUS_CHOICES, default="pending")
    created_at = models.DateTimeField(auto_now_add=True)
    dispatched_at = models.DateTimeField(null=True, blank=True)
    completed_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        ordering = ["-created_at"]

    def mark_sent(self):
        self.status = "sent"
        self.dispatched_at = timezone.now()
        self.save(update_fields=["status", "dispatched_at"])

    def __str__(self):
        return f"{self.edge_id}:{self.action} ({self.status})"
