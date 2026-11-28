import type { ConversationDTO, ProjectDTO } from "@/types";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuSub,
  DropdownMenuSubContent,
  DropdownMenuSubTrigger,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { cn } from "@/lib/utils";
import { ChevronRight, Folder, FolderInput, FolderMinus, FolderOpen, Loader2, MoreHorizontal, Pencil, Pin, PinOff, SquarePen, Trash2 } from "lucide-react";
import { useState, type ReactNode } from "react";
import { ConversationTitle } from "./ConversationTitle";

export type ConversationLocation = "pinned" | "project" | "other";

export function ConversationGroupHeader({
  label,
  collapsed,
  onToggle,
  actions,
}: {
  label: string;
  collapsed: boolean;
  onToggle: () => void;
  actions?: ReactNode;
}) {
  return (
    <div className="flex items-center gap-1 px-3 py-1.5 text-xs text-muted-foreground">
      <button type="button" className="flex flex-1 items-center gap-1 text-left" onClick={onToggle}>
        <ChevronRight className={cn("size-3 transition-transform", !collapsed && "rotate-90")} />
        {label}
      </button>
      {actions}
    </div>
  );
}

export function ProjectRow({
  project,
  collapsed,
  onToggle,
  onNewConversation,
  onViewFiles,
  onEdit,
  onDelete,
}: {
  project: ProjectDTO;
  collapsed: boolean;
  onToggle: () => void;
  onNewConversation: () => void;
  onViewFiles: () => void;
  onEdit: () => void;
  onDelete: () => void;
}) {
  return (
    <div className="group flex items-center gap-1 px-3 py-1.5 text-sm">
      <button type="button" className="flex flex-1 items-center gap-1.5 text-left" onClick={onToggle}>
        <ChevronRight className={cn("size-3 shrink-0 transition-transform", !collapsed && "rotate-90")} />
        <Folder className="size-3.5 shrink-0 text-muted-foreground" />
        <span className="truncate">{project.name}</span>
      </button>
      <Button
        variant="ghost"
        size="icon-xs"
        className="opacity-0 group-hover:opacity-100"
        title="在该项目中新建会话"
        onClick={onNewConversation}
      >
        <SquarePen className="size-3.5" />
      </Button>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button variant="ghost" size="icon-xs" className="opacity-0 group-hover:opacity-100">
            <MoreHorizontal className="size-3.5" />
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="start">
          <DropdownMenuItem onClick={onViewFiles}>
            <FolderOpen className="size-3.5" />
            查看文件
          </DropdownMenuItem>
          <DropdownMenuItem onClick={onEdit}>
            <Pencil className="size-3.5" />
            编辑项目
          </DropdownMenuItem>
          <DropdownMenuSeparator />
          <DropdownMenuItem variant="destructive" onClick={onDelete}>
            <Trash2 className="size-3.5" />
            删除项目
          </DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>
    </div>
  );
}

export function ConversationItem({
  convo,
  location,
  active,
  busy,
  renaming,
  renameDraft,
  projects,
  onSelect,
  onRenameStart,
  onRenameChange,
  onRenameConfirm,
  onRenameCancel,
  onTogglePin,
  onMoveToProject,
  onDelete,
}: {
  convo: ConversationDTO;
  location: ConversationLocation;
  active: boolean;
  busy: boolean;
  renaming: boolean;
  renameDraft: string;
  projects: ProjectDTO[];
  onSelect: () => void;
  onRenameStart: () => void;
  onRenameChange: (value: string) => void;
  onRenameConfirm: () => void;
  onRenameCancel: () => void;
  onTogglePin: () => void;
  onMoveToProject: (projectId: number | null) => void;
  onDelete: () => void;
}) {
  const [menuOpen, setMenuOpen] = useState(false);

  return (
    <div
      data-menu-open={menuOpen}
      className={cn(
        "conversation-item group relative flex cursor-pointer items-center gap-1 overflow-hidden py-1.5 pr-2 text-sm hover:bg-muted has-[:focus-visible]:bg-muted",
        location === "project" ? "pl-8" : "px-3",
        active && "bg-muted",
        menuOpen && "bg-muted",
      )}
      onClick={() => { if (!renaming) onSelect(); }}
    >
      {renaming ? (
        <input
          autoFocus
          value={renameDraft}
          onChange={(e) => onRenameChange(e.target.value)}
          onClick={(e) => e.stopPropagation()}
          onKeyDown={(e) => {
            if (e.key === "Enter") onRenameConfirm();
            if (e.key === "Escape") onRenameCancel();
          }}
          onBlur={onRenameConfirm}
          className="flex-1 rounded bg-background px-1.5 py-0.5 text-sm outline-none ring-1 ring-ring"
        />
      ) : (
        <>
          <ConversationTitle title={convo.title ?? "新对话"} />
          {busy && (
            <Loader2
              aria-label="正在执行"
              className={cn(
                "size-3 shrink-0 animate-spin text-muted-foreground transition-opacity group-hover:opacity-0 group-has-[:focus-visible]:opacity-0 max-md:opacity-0",
                menuOpen && "opacity-0",
              )}
            />
          )}
          <div
            className={cn(
              "pointer-events-none absolute inset-y-0 right-0 flex items-center gap-1 bg-gradient-to-l from-muted via-muted to-transparent pr-2 pl-8 opacity-0 transition-opacity duration-150",
              "group-hover:pointer-events-auto group-hover:opacity-100 group-has-[:focus-visible]:pointer-events-auto group-has-[:focus-visible]:opacity-100",
              "max-md:pointer-events-auto max-md:opacity-100",
              menuOpen && "pointer-events-auto opacity-100",
            )}
            onClick={(e) => e.stopPropagation()}
          >
            {!busy && (
              <Button
                variant="ghost"
                size="icon-xs"
                title={location === "pinned" ? "取消钉选" : "钉选"}
                onClick={(e) => { e.stopPropagation(); onTogglePin(); }}
              >
                {location === "pinned" ? <PinOff className="size-3" /> : <Pin className="size-3" />}
              </Button>
            )}
            <DropdownMenu open={menuOpen} onOpenChange={setMenuOpen}>
              <DropdownMenuTrigger asChild>
                <Button
                  variant="ghost"
                  size="icon-xs"
                  title="更多操作"
                  aria-label="更多操作"
                  onClick={(e) => e.stopPropagation()}
                >
                  <MoreHorizontal className="size-3.5" />
                </Button>
              </DropdownMenuTrigger>
              <DropdownMenuContent align="start" onClick={(e) => e.stopPropagation()}>
                <DropdownMenuItem onClick={() => { setMenuOpen(false); onRenameStart(); }}>
                  <Pencil className="size-3.5" />
                  重命名
                </DropdownMenuItem>
                <DropdownMenuItem onClick={onTogglePin}>
                  {convo.pinned ? <PinOff className="size-3.5" /> : <Pin className="size-3.5" />}
                  {convo.pinned ? "取消钉选" : "钉选"}
                </DropdownMenuItem>
                {location === "project" ? (
                  <DropdownMenuItem onClick={() => onMoveToProject(null)}>
                    <FolderMinus className="size-3.5" />
                    从项目中移除
                  </DropdownMenuItem>
                ) : (
                  <DropdownMenuSub>
                    <DropdownMenuSubTrigger>
                      <FolderInput className="size-3.5" />
                      移入项目
                    </DropdownMenuSubTrigger>
                    <DropdownMenuSubContent>
                      {projects.length === 0 && (
                        <DropdownMenuItem disabled>暂无项目</DropdownMenuItem>
                      )}
                      {projects.map((p) => (
                        <DropdownMenuItem key={p.id} onClick={() => onMoveToProject(p.id)}>
                          <Folder className="size-3.5" />
                          {p.name}
                        </DropdownMenuItem>
                      ))}
                    </DropdownMenuSubContent>
                  </DropdownMenuSub>
                )}
                <DropdownMenuSeparator />
                <DropdownMenuItem variant="destructive" onClick={onDelete}>
                  <Trash2 className="size-3.5" />
                  删除
                </DropdownMenuItem>
              </DropdownMenuContent>
            </DropdownMenu>
          </div>
        </>
      )}
    </div>
  );
}
