from blog.models import Command, Post
from rest_framework import serializers


class PostSerializer(serializers.ModelSerializer):
    id = serializers.IntegerField(read_only=True)
    author = serializers.PrimaryKeyRelatedField(read_only=True)

    class Meta:
        model = Post
        fields = (
            "id",
            "author",
            "title",
            "text",
            "created_date",
            "published_date",
            "image",
            "label",
            "person_name",
            "edge_id",
            "bbox_x1",
            "bbox_y1",
            "bbox_x2",
            "bbox_y2",
        )
        read_only_fields = ("created_date", "published_date")


class CommandSerializer(serializers.ModelSerializer):
    id = serializers.IntegerField(read_only=True)

    class Meta:
        model = Command
        fields = (
            "id",
            "edge_id",
            "post",
            "action",
            "text",
            "volume",
            "status",
            "created_at",
            "dispatched_at",
            "completed_at",
        )
        read_only_fields = ("status", "created_at", "dispatched_at", "completed_at")
