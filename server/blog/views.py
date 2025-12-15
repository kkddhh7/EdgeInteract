from django.shortcuts import render, get_object_or_404, redirect
from django.utils import timezone
from rest_framework import viewsets
from rest_framework.authentication import TokenAuthentication
from rest_framework.decorators import action
from rest_framework.permissions import IsAuthenticated
from rest_framework.response import Response

from .forms import PostForm
from .models import Command, Post
from .serializers import CommandSerializer, PostSerializer


class BlogImageViewSet(viewsets.ModelViewSet):
    serializer_class = PostSerializer
    authentication_classes = [TokenAuthentication]
    permission_classes = [IsAuthenticated]

    def get_queryset(self):
        queryset = Post.objects.all().order_by("-created_date")
        label = self.request.query_params.get("label")
        edge_id = self.request.query_params.get("edge_id")
        if label:
            queryset = queryset.filter(label=label)
        if edge_id:
            queryset = queryset.filter(edge_id=edge_id)
        return queryset

    def perform_create(self, serializer):
        serializer.save(author=self.request.user, published_date=timezone.now())

    @action(detail=False, methods=["get"], url_path="latest_id")
    def latest_id(self, request):
        """
        Lightweight change-check endpoint.
        Respects the same query params as list() via get_queryset() (e.g. label, edge_id).
        Returns: {"latest_id": <int>}
        """
        latest = self.get_queryset().order_by("-id").values_list("id", flat=True).first()
        return Response({"latest_id": int(latest or 0)})


class CommandViewSet(viewsets.ModelViewSet):
    serializer_class = CommandSerializer
    authentication_classes = [TokenAuthentication]
    permission_classes = [IsAuthenticated]
    queryset = Command.objects.all()

    def get_queryset(self):
        queryset = Command.objects.all()
        edge_id = self.request.query_params.get("edge_id")
        if edge_id:
            queryset = queryset.filter(edge_id=edge_id)
        return queryset.order_by("-created_at")

    def perform_create(self, serializer):
        serializer.save()

    @action(detail=False, methods=["get"], url_path="pending")
    def pending_commands(self, request):
        edge_id = request.query_params.get("edge_id")
        queryset = self.get_queryset().filter(status="pending")
        if edge_id:
            queryset = queryset.filter(edge_id=edge_id)

        # Serializer.data is lazily evaluated; force evaluation before we mutate the queryset
        serializer = self.get_serializer(queryset, many=True)
        data = serializer.data
        queryset.update(status="sent", dispatched_at=timezone.now())
        return Response(data)


# 기본 웹 페이지용 뷰 (API 아님)
def post_list(request):
    posts = Post.objects.filter(published_date__lte=timezone.now()).order_by("-published_date")
    return render(request, "blog/post_list.html", {"posts": posts})


def post_detail(request, pk):
    post = get_object_or_404(Post, pk=pk)
    return render(request, "blog/post_detail.html", {"post": post})


def post_new(request):
    if request.method == "POST":
        form = PostForm(request.POST)
        if form.is_valid():
            post = form.save(commit=False)
            post.author = request.user
            post.published_date = timezone.now()
            post.save()
            return redirect("post_detail", pk=post.pk)
    else:
        form = PostForm()
    return render(request, "blog/post_edit.html", {"form": form})


def post_edit(request, pk):
    post = get_object_or_404(Post, pk=pk)
    if request.method == "POST":
        form = PostForm(request.POST, instance=post)
        if form.is_valid():
            post = form.save(commit=False)
            post.author = request.user
            post.published_date = timezone.now()
            post.save()
            return redirect("post_detail", pk=post.pk)
    else:
        form = PostForm(instance=post)
    return render(request, "blog/post_edit.html", {"form": form})


def js_test(request):
    return render(request, "blog/js_test.html")
