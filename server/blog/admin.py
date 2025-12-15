from django.contrib import admin

from .models import Command, Post


@admin.register(Post)
class PostAdmin(admin.ModelAdmin):
    list_display = ("id", "title", "label", "person_name", "edge_id", "published_date")
    list_filter = ("label", "edge_id")
    search_fields = ("title", "text", "person_name", "edge_id")


@admin.register(Command)
class CommandAdmin(admin.ModelAdmin):
    list_display = ("id", "edge_id", "action", "status", "post", "created_at", "dispatched_at")
    list_filter = ("status", "action", "edge_id")
    search_fields = ("edge_id", "text")
