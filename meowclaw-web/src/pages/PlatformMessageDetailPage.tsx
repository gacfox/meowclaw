import { useEffect, useRef, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { format } from "date-fns";
import { ArrowLeft, Trash2 } from "lucide-react";
import { toast } from "sonner";
import {
  deletePlatformMessages,
  getPlatformMessage,
  markPlatformMessagesRead,
  notifyPlatformMessageChanged,
} from "@/services/platform-message";
import type { PlatformMessageDTO } from "@/types";
import { MarkdownRenderer } from "@/components/markdown/MarkdownRenderer";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  AlertDialog, AlertDialogAction, AlertDialogCancel, AlertDialogContent, AlertDialogDescription, AlertDialogFooter, AlertDialogHeader, AlertDialogTitle,
} from "@/components/ui/alert-dialog";

export function PlatformMessageDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const [detail, setDetail] = useState<PlatformMessageDTO | null>(null);
  const [loading, setLoading] = useState(true);
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const markedReadIdsRef = useRef(new Set<number>());

  useEffect(() => {
    const messageId = Number(id);
    if (!Number.isInteger(messageId) || messageId <= 0) {
      toast.error("站内信不存在");
      navigate("/platform-message", { replace: true });
      return;
    }

    let active = true;
    setLoading(true);
    setDetail(null);

    const load = async () => {
      try {
        const message = await getPlatformMessage(messageId);
        if (!active) return;
        setDetail(message);
        setLoading(false);

        if (!message.read && !markedReadIdsRef.current.has(message.id)) {
          markedReadIdsRef.current.add(message.id);
          try {
            await markPlatformMessagesRead([message.id]);
            notifyPlatformMessageChanged();
            if (active) {
              setDetail((current) => current?.id === message.id
                ? { ...current, read: true, readAt: current.readAt ?? Date.now() }
                : current);
            }
          } catch (err) {
            if (active) toast.error(err instanceof Error ? err.message : "标记已读失败");
          }
        }
      } catch (err) {
        if (!active) return;
        toast.error(err instanceof Error ? err.message : "站内信不存在或加载失败");
        navigate("/platform-message", { replace: true });
      } finally {
        if (active) setLoading(false);
      }
    };

    void load();
    return () => {
      active = false;
    };
  }, [id, navigate]);

  const handleDelete = async () => {
    if (!detail) return;
    setDeleting(true);
    try {
      await deletePlatformMessages([detail.id]);
      toast.success("站内信已删除");
      notifyPlatformMessageChanged();
      setDeleteOpen(false);
      navigate("/platform-message", { replace: true });
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "删除站内信失败");
    } finally {
      setDeleting(false);
    }
  };

  return (
    <div className="mx-auto flex w-full max-w-4xl flex-col gap-6">
      <div className="flex items-center justify-between gap-3">
        <Button variant="outline" onClick={() => navigate("/platform-message")}>
          <ArrowLeft className="mr-1 size-4" />
          返回站内信
        </Button>
        <Button
          variant="destructive"
          disabled={!detail || loading || deleting}
          onClick={() => setDeleteOpen(true)}
        >
          <Trash2 className="mr-1 size-4" />
          删除
        </Button>
      </div>

      {loading ? (
        <div className="flex h-64 items-center justify-center rounded-lg border text-muted-foreground">加载中...</div>
      ) : detail ? (
        <>
          <section className="flex flex-col gap-4 border-b pb-6">
            <div className="flex flex-wrap items-start justify-between gap-3">
              <h1 className="min-w-0 flex-1 break-words text-2xl font-semibold leading-tight">{detail.title}</h1>
              <Badge variant={detail.read ? "secondary" : "default"}>{detail.read ? "已读" : "未读"}</Badge>
            </div>
            <dl className="grid gap-2 text-sm sm:grid-cols-[auto_1fr] sm:gap-x-3">
              <dt className="text-muted-foreground">From 智能体</dt>
              <dd className="break-words">{detail.agentName || `智能体 #${detail.agentId}`}</dd>
              <dt className="text-muted-foreground">发送时间</dt>
              <dd>{format(detail.createdAt, "yyyy-MM-dd HH:mm:ss")}</dd>
            </dl>
          </section>

          <article className="min-h-48 rounded-lg border bg-card p-4 sm:p-6">
            {detail.content ? (
              <MarkdownRenderer content={detail.content} className="leading-7" />
            ) : (
              <p className="text-muted-foreground">暂无正文</p>
            )}
          </article>
        </>
      ) : null}

      <AlertDialog open={deleteOpen} onOpenChange={(open) => { if (!deleting) setDeleteOpen(open); }}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>确认删除站内信</AlertDialogTitle>
            <AlertDialogDescription>
              确定要物理删除这条站内信吗？删除后不可恢复，并将返回站内信列表。
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel disabled={deleting}>取消</AlertDialogCancel>
            <AlertDialogAction
              variant="destructive"
              disabled={deleting}
              onClick={(event) => {
                event.preventDefault();
                void handleDelete();
              }}
            >
              {deleting ? "删除中..." : "确认删除"}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </div>
  );
}
