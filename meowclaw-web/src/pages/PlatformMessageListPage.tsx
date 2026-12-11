import { useCallback, useEffect, useMemo, useState } from "react";
import { useNavigate } from "react-router-dom";
import type { DateRange } from "react-day-picker";
import { endOfDay, format, startOfDay } from "date-fns";
import { CalendarIcon, Mail, MailCheck, RefreshCw, RotateCcw, Search, Trash2 } from "lucide-react";
import { toast } from "sonner";
import { listAgents } from "@/services/agent";
import {
  deletePlatformMessages,
  getPlatformMessageUnreadCount,
  listPlatformMessages,
  markPlatformMessageUnread,
  markPlatformMessagesRead,
  notifyPlatformMessageChanged,
} from "@/services/platform-message";
import type { AgentDTO, PageResult, PlatformMessageListItemDTO, PlatformMessageReadStatus } from "@/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Calendar } from "@/components/ui/calendar";
import { Checkbox } from "@/components/ui/checkbox";
import {
  Table, TableBody, TableCell, TableHead, TableHeader, TableRow,
} from "@/components/ui/table";
import {
  Pagination, PaginationContent, PaginationEllipsis, PaginationItem, PaginationLink, PaginationNext, PaginationPrevious,
} from "@/components/ui/pagination";
import {
  AlertDialog, AlertDialogAction, AlertDialogCancel, AlertDialogContent, AlertDialogDescription, AlertDialogFooter, AlertDialogHeader, AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { cn } from "@/lib/utils";

const DEFAULT_SIZE = 20;
const ALL_VALUE = "ALL";

interface Filters {
  readStatus: PlatformMessageReadStatus;
  agentId: string;
  keyword: string;
  range?: DateRange;
}

const defaultFilters: Filters = {
  readStatus: "ALL",
  agentId: ALL_VALUE,
  keyword: "",
  range: undefined,
};

function formatRange(range?: DateRange): string {
  if (!range?.from) return "选择时间范围";
  const from = format(range.from, "yyyy-MM-dd");
  if (!range.to) return from;
  return `${from} ~ ${format(range.to, "yyyy-MM-dd")}`;
}

export function PlatformMessageListPage() {
  const navigate = useNavigate();
  const [agents, setAgents] = useState<AgentDTO[]>([]);
  const [filters, setFilters] = useState<Filters>(defaultFilters);
  const [appliedFilters, setAppliedFilters] = useState<Filters>(defaultFilters);
  const [data, setData] = useState<PageResult<PlatformMessageListItemDTO>>({ list: [], total: 0, current: 1, pageSize: DEFAULT_SIZE });
  const [unreadCount, setUnreadCount] = useState(0);
  const [loading, setLoading] = useState(false);
  const [selectedIds, setSelectedIds] = useState<Set<number>>(new Set());
  const [operating, setOperating] = useState(false);
  const [deleteIds, setDeleteIds] = useState<number[]>([]);

  const load = useCallback(async (page: number, currentFilters: Filters) => {
    setLoading(true);
    try {
      setData(await listPlatformMessages({
        readStatus: currentFilters.readStatus,
        agentId: currentFilters.agentId === ALL_VALUE ? undefined : Number(currentFilters.agentId),
        keyword: currentFilters.keyword.trim() || undefined,
        startTime: currentFilters.range?.from ? startOfDay(currentFilters.range.from).getTime() : undefined,
        endTime: currentFilters.range?.to ? endOfDay(currentFilters.range.to).getTime() : undefined,
        page,
        size: DEFAULT_SIZE,
      }));
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "站内信加载失败");
    } finally {
      setLoading(false);
    }
  }, []);

  const refreshUnreadCount = useCallback(async () => {
    try {
      setUnreadCount(await getPlatformMessageUnreadCount());
    } catch {
      // 未读数请求失败时保留旧值，列表错误由 load 统一提示
    }
  }, []);

  useEffect(() => {
    listAgents().then(setAgents).catch(() => {});
  }, []);

  useEffect(() => {
    setSelectedIds(new Set());
    void load(1, appliedFilters);
    void refreshUnreadCount();
  }, [appliedFilters, load, refreshUnreadCount]);

  const handleQuery = () => {
    setAppliedFilters({ ...filters });
    setSelectedIds(new Set());
  };

  const handleReset = () => {
    setFilters(defaultFilters);
    setAppliedFilters(defaultFilters);
    setSelectedIds(new Set());
  };

  const handleRefresh = () => {
    setSelectedIds(new Set());
    void load(data.current, appliedFilters);
    void refreshUnreadCount();
  };

  const handlePageChange = (page: number) => {
    if (loading || operating || page === data.current) return;
    setSelectedIds(new Set());
    void load(page, appliedFilters);
  };

  const handleToggleSelect = (id: number) => {
    setSelectedIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const pageIds = useMemo(() => data.list.map((item) => item.id), [data.list]);
  const pageSelectedAll = pageIds.length > 0 && pageIds.every((id) => selectedIds.has(id));
  const pageSelectedPartial = pageIds.some((id) => selectedIds.has(id)) && !pageSelectedAll;
  const selectedUnreadIds = useMemo(
    () => data.list.filter((item) => selectedIds.has(item.id) && !item.read).map((item) => item.id),
    [data.list, selectedIds],
  );

  const handleTogglePageSelect = () => {
    setSelectedIds((prev) => {
      const next = new Set(prev);
      if (pageSelectedAll) pageIds.forEach((id) => next.delete(id));
      else pageIds.forEach((id) => next.add(id));
      return next;
    });
  };

  const handleMarkRead = async (ids: number[]) => {
    if (ids.length === 0) return;
    setOperating(true);
    try {
      await markPlatformMessagesRead(ids);
      toast.success(`已将 ${ids.length} 条站内信标为已读`);
      setSelectedIds(new Set());
      notifyPlatformMessageChanged();
      const remainingTotal = appliedFilters.readStatus === "UNREAD"
        ? Math.max(0, data.total - ids.length)
        : data.total;
      const nextPage = Math.min(data.current, Math.max(1, Math.ceil(remainingTotal / DEFAULT_SIZE)));
      await Promise.all([load(nextPage, appliedFilters), refreshUnreadCount()]);
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "标记已读失败");
    } finally {
      setOperating(false);
    }
  };

  const handleMarkUnread = async (id: number) => {
    setOperating(true);
    try {
      await markPlatformMessageUnread(id);
      toast.success("已将站内信标为未读");
      setSelectedIds(new Set());
      notifyPlatformMessageChanged();
      const remainingTotal = appliedFilters.readStatus === "READ" ? Math.max(0, data.total - 1) : data.total;
      const nextPage = Math.min(data.current, Math.max(1, Math.ceil(remainingTotal / DEFAULT_SIZE)));
      await Promise.all([load(nextPage, appliedFilters), refreshUnreadCount()]);
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "标记未读失败");
    } finally {
      setOperating(false);
    }
  };

  const handleDelete = async () => {
    if (deleteIds.length === 0) return;
    setOperating(true);
    try {
      await deletePlatformMessages(deleteIds);
      toast.success(`已删除 ${deleteIds.length} 条站内信`);
      setSelectedIds(new Set());
      setDeleteIds([]);
      notifyPlatformMessageChanged();
      const remainingTotal = Math.max(0, data.total - deleteIds.length);
      const nextPage = Math.min(data.current, Math.max(1, Math.ceil(remainingTotal / DEFAULT_SIZE)));
      await Promise.all([load(nextPage, appliedFilters), refreshUnreadCount()]);
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "删除站内信失败");
    } finally {
      setOperating(false);
    }
  };

  const totalPages = Math.max(1, Math.ceil(data.total / data.pageSize));
  const pageNumbers = useMemo(() => {
    const pages: (number | "ellipsis")[] = [];
    const maxVisible = 7;
    if (totalPages <= maxVisible) {
      for (let i = 1; i <= totalPages; i++) pages.push(i);
      return pages;
    }
    pages.push(1);
    const start = Math.max(2, data.current - 2);
    const end = Math.min(totalPages - 1, data.current + 2);
    if (start > 2) pages.push("ellipsis");
    for (let i = start; i <= end; i++) pages.push(i);
    if (end < totalPages - 1) pages.push("ellipsis");
    pages.push(totalPages);
    return pages;
  }, [data.current, totalPages]);

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <h1 className="text-2xl font-semibold">站内信</h1>
          <Badge variant="secondary">未读 {unreadCount}</Badge>
        </div>
        <Button
          variant="outline"
          size="icon"
          onClick={handleRefresh}
          title="刷新"
          aria-label="刷新站内信"
          disabled={loading || operating}
        >
          <RefreshCw className={loading ? "size-4 animate-spin" : "size-4"} />
        </Button>
      </div>

      <div className="flex flex-wrap items-end gap-3 rounded-lg border bg-card p-4">
        <div className="flex min-w-[120px] flex-col gap-1.5">
          <Label className="text-xs text-muted-foreground">读取状态</Label>
          <Select
            value={filters.readStatus}
            onValueChange={(value) => setFilters((prev) => ({
              ...prev,
              readStatus: value as PlatformMessageReadStatus,
            }))}
          >
            <SelectTrigger className="w-[120px]">
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              <SelectItem value="ALL">全部</SelectItem>
              <SelectItem value="UNREAD">未读</SelectItem>
              <SelectItem value="READ">已读</SelectItem>
            </SelectContent>
          </Select>
        </div>

        <div className="flex min-w-[160px] flex-col gap-1.5">
          <Label className="text-xs text-muted-foreground">From 智能体</Label>
          <Select
            value={filters.agentId}
            onValueChange={(value) => setFilters((prev) => ({ ...prev, agentId: value }))}
          >
            <SelectTrigger className="w-[160px]">
              <SelectValue placeholder="全部" />
            </SelectTrigger>
            <SelectContent>
              <SelectItem value={ALL_VALUE}>全部</SelectItem>
              {agents.map((agent) => (
                <SelectItem key={agent.id} value={String(agent.id)}>{agent.name}</SelectItem>
              ))}
            </SelectContent>
          </Select>
        </div>

        <div className="flex min-w-[240px] flex-col gap-1.5">
          <Label className="text-xs text-muted-foreground">时间范围</Label>
          <Popover>
            <PopoverTrigger asChild>
              <Button variant="outline" className="w-[240px] justify-start text-left font-normal">
                <CalendarIcon className="mr-2 size-4" />
                {formatRange(filters.range)}
              </Button>
            </PopoverTrigger>
            <PopoverContent className="w-auto p-0" align="start">
              <Calendar
                mode="range"
                selected={filters.range}
                onSelect={(range) => setFilters((prev) => ({ ...prev, range }))}
                numberOfMonths={2}
                disabled={{ after: new Date() }}
              />
            </PopoverContent>
          </Popover>
        </div>

        <div className="flex min-w-[200px] flex-col gap-1.5">
          <Label className="text-xs text-muted-foreground">关键字</Label>
          <div className="relative">
            <Search className="absolute left-2.5 top-2.5 size-4 text-muted-foreground" />
            <Input
              placeholder="搜索标题或正文"
              className="pl-9"
              value={filters.keyword}
              onChange={(event) => setFilters((prev) => ({ ...prev, keyword: event.target.value }))}
              onKeyDown={(event) => event.key === "Enter" && handleQuery()}
            />
          </div>
        </div>

        <div className="flex items-center gap-2">
          <Button variant="outline" onClick={handleReset} disabled={loading || operating}>
            <RotateCcw className="mr-1 size-4" />
            重置
          </Button>
          <Button onClick={handleQuery} disabled={loading || operating}>
            <Search className="mr-1 size-4" />
            查询
          </Button>
        </div>
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="text-sm text-muted-foreground">
          共 {data.total} 条
          {selectedIds.size > 0 && <span className="ml-2">已选 {selectedIds.size} 条</span>}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Button
            variant="outline"
            disabled={selectedUnreadIds.length === 0 || operating || loading}
            onClick={() => void handleMarkRead(selectedUnreadIds)}
          >
            <MailCheck className="mr-1 size-4" />
            {operating ? "处理中..." : "标为已读"}
          </Button>
          <Button
            variant="destructive"
            disabled={selectedIds.size === 0 || operating || loading}
            onClick={() => setDeleteIds(Array.from(selectedIds))}
          >
            <Trash2 className="mr-1 size-4" />
            批量删除
          </Button>
        </div>
      </div>

      <div className="rounded-lg border">
        <Table className="min-w-[1000px]" aria-busy={loading}>
          <TableHeader>
            <TableRow>
              <TableHead className="w-12">
                <Checkbox
                  aria-label="选择当前页站内信"
                  checked={pageSelectedPartial ? "indeterminate" : pageSelectedAll}
                  disabled={pageIds.length === 0 || loading || operating}
                  onCheckedChange={handleTogglePageSelect}
                />
              </TableHead>
              <TableHead className="w-[280px]">标题</TableHead>
              <TableHead>内容预览</TableHead>
              <TableHead className="w-40">From 智能体</TableHead>
              <TableHead className="w-48">发送时间</TableHead>
              <TableHead className="w-32 text-right">操作</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {loading && data.list.length === 0 ? (
              <TableRow>
                <TableCell colSpan={6} className="h-40 text-center text-muted-foreground">加载中...</TableCell>
              </TableRow>
            ) : data.list.length === 0 ? (
              <TableRow>
                <TableCell colSpan={6} className="h-40 text-center text-muted-foreground">暂无站内信</TableCell>
              </TableRow>
            ) : (
              data.list.map((item) => (
                <TableRow
                  key={item.id}
                  className="cursor-pointer"
                  onClick={() => navigate(`/platform-message/${item.id}`)}
                >
                  <TableCell onClick={(event) => event.stopPropagation()}>
                    <Checkbox
                      aria-label={`选择站内信 ${item.title}`}
                      checked={selectedIds.has(item.id)}
                      disabled={operating}
                      onCheckedChange={() => handleToggleSelect(item.id)}
                    />
                  </TableCell>
                  <TableCell className="max-w-[280px]">
                    <div className="flex min-w-0 items-center gap-2">
                      <span
                        aria-label={item.read ? "已读" : "未读"}
                        className={cn("size-2 shrink-0 rounded-full", !item.read && "bg-primary")}
                      />
                      <span className={cn("truncate", !item.read && "font-semibold")} title={item.title}>
                        {item.title}
                      </span>
                    </div>
                  </TableCell>
                  <TableCell className="max-w-md text-muted-foreground">
                    <span className="block truncate" title={item.contentPreview}>{item.contentPreview || "-"}</span>
                  </TableCell>
                  <TableCell className="max-w-40 truncate" title={item.agentName}>
                    {item.agentName || `智能体 #${item.agentId}`}
                  </TableCell>
                  <TableCell className="text-muted-foreground">
                    {format(item.createdAt, "yyyy-MM-dd HH:mm:ss")}
                  </TableCell>
                  <TableCell onClick={(event) => event.stopPropagation()}>
                    <div className="flex justify-end gap-1">
                      {item.read ? (
                        <Button
                          variant="ghost"
                          size="icon-xs"
                          title="标为未读"
                          aria-label={`将 ${item.title} 标为未读`}
                          disabled={operating || loading}
                          onClick={() => void handleMarkUnread(item.id)}
                        >
                          <Mail className="size-4" />
                        </Button>
                      ) : (
                        <Button
                          variant="ghost"
                          size="icon-xs"
                          title="标为已读"
                          aria-label={`将 ${item.title} 标为已读`}
                          disabled={operating || loading}
                          onClick={() => void handleMarkRead([item.id])}
                        >
                          <MailCheck className="size-4" />
                        </Button>
                      )}
                      <Button
                        variant="ghost"
                        size="icon-xs"
                        className="text-destructive"
                        title="删除"
                        aria-label={`删除 ${item.title}`}
                        disabled={operating || loading}
                        onClick={() => setDeleteIds([item.id])}
                      >
                        <Trash2 className="size-4" />
                      </Button>
                    </div>
                  </TableCell>
                </TableRow>
              ))
            )}
          </TableBody>
        </Table>
      </div>

      {totalPages > 1 && (
        <Pagination>
          <PaginationContent>
            <PaginationItem>
              <PaginationPrevious
                onClick={() => data.current > 1 && handlePageChange(data.current - 1)}
                className={data.current <= 1 || loading || operating ? "pointer-events-none opacity-50" : ""}
                text="上一页"
              />
            </PaginationItem>
            {pageNumbers.map((page, idx) => (
              <PaginationItem key={`${page}-${idx}`}>
                {page === "ellipsis" ? (
                  <PaginationEllipsis />
                ) : (
                  <PaginationLink
                    isActive={page === data.current}
                    onClick={() => handlePageChange(page)}
                    className={loading || operating ? "pointer-events-none opacity-50" : ""}
                  >
                    {page}
                  </PaginationLink>
                )}
              </PaginationItem>
            ))}
            <PaginationItem>
              <PaginationNext
                onClick={() => data.current < totalPages && handlePageChange(data.current + 1)}
                className={data.current >= totalPages || loading || operating ? "pointer-events-none opacity-50" : ""}
                text="下一页"
              />
            </PaginationItem>
          </PaginationContent>
        </Pagination>
      )}

      <AlertDialog
        open={deleteIds.length > 0}
        onOpenChange={(open) => { if (!open && !operating) setDeleteIds([]); }}
      >
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>确认删除站内信</AlertDialogTitle>
            <AlertDialogDescription>
              确定要物理删除选中的 {deleteIds.length} 条站内信吗？删除后不可恢复。
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel disabled={operating}>取消</AlertDialogCancel>
            <AlertDialogAction
              variant="destructive"
              disabled={operating}
              onClick={(event) => {
                event.preventDefault();
                void handleDelete();
              }}
            >
              {operating ? "删除中..." : "确认删除"}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </div>
  );
}
