import { useRef, useState, type DragEvent, type RefObject } from "react";
import { toast } from "sonner";
import { ArrowUp, Brain, ImagePlus, Loader2, Plus, Shield, Square, X } from "lucide-react";
import type { GuardrailPolicyDTO } from "@/types";
import { Button } from "@/components/ui/button";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { cn } from "@/lib/utils";
import { ContextUsageGauge } from "./ContextUsageGauge";

const SUPPORTED_IMAGE_ACCEPT = "image/png,image/jpeg,image/webp,image/gif";
const SUPPORTED_IMAGE_TYPES = new Set(SUPPORTED_IMAGE_ACCEPT.split(","));

function isFileDrag(event: DragEvent): boolean {
  return Array.from(event.dataTransfer.types).includes("Files");
}

function hasSupportedImage(dataTransfer: DataTransfer): boolean {
  const fileItems = Array.from(dataTransfer.items).filter((item) => item.kind === "file");
  return fileItems.length === 0 || fileItems.some((item) => SUPPORTED_IMAGE_TYPES.has(item.type));
}

export interface ChatPendingImage {
  dataUrl: string;
  name: string;
}

interface ChatComposerProps {
  pendingImages: ChatPendingImage[];
  input: string;
  canVision: boolean;
  isRunning: boolean;
  stopping: boolean;
  reasoningEffort: string | null;
  effortOptions: string[];
  policies: GuardrailPolicyDTO[];
  currentGuardrailPolicyId: number | null | undefined;
  showContextUsage: boolean;
  contextPromptTokens: number;
  contextLength: number;
  textareaRef: RefObject<HTMLTextAreaElement | null>;
  onInputChange: (value: string) => void;
  onRemoveImage: (index: number) => void;
  onFilesSelected: (files: FileList | File[] | null) => void;
  onSend: () => void;
  onStop: () => void;
  onReasoningEffortChange: (value: string) => void;
  onPolicyChange: (value: string) => void;
}

export function ChatComposer({
  pendingImages,
  input,
  canVision,
  isRunning,
  stopping,
  reasoningEffort,
  effortOptions,
  policies,
  currentGuardrailPolicyId,
  showContextUsage,
  contextPromptTokens,
  contextLength,
  textareaRef,
  onInputChange,
  onRemoveImage,
  onFilesSelected,
  onSend,
  onStop,
  onReasoningEffortChange,
  onPolicyChange,
}: ChatComposerProps) {
  const fileInputRef = useRef<HTMLInputElement>(null);
  const dragDepthRef = useRef(0);
  const [isDragging, setIsDragging] = useState(false);
  const canAddImages = canVision && !isRunning;

  const ensureCanAddImages = () => {
    if (isRunning) {
      toast.error("执行中仅支持文本插嘴");
      return false;
    }
    if (!canVision) {
      toast.error("当前模型不支持图片输入");
      return false;
    }
    return true;
  };

  const resetDragState = () => {
    dragDepthRef.current = 0;
    setIsDragging(false);
  };

  const handleDragEnter = (event: DragEvent<HTMLDivElement>) => {
    if (!isFileDrag(event)) return;
    event.preventDefault();
    dragDepthRef.current += 1;
    setIsDragging(canAddImages && hasSupportedImage(event.dataTransfer));
  };

  const handleDragOver = (event: DragEvent<HTMLDivElement>) => {
    if (!isFileDrag(event)) return;
    event.preventDefault();
    const canDrop = canAddImages && hasSupportedImage(event.dataTransfer);
    event.dataTransfer.dropEffect = canDrop ? "copy" : "none";
    setIsDragging(canDrop);
  };

  const handleDragLeave = (event: DragEvent<HTMLDivElement>) => {
    if (!isFileDrag(event)) return;
    dragDepthRef.current = Math.max(0, dragDepthRef.current - 1);
    if (dragDepthRef.current === 0) setIsDragging(false);
  };

  const handleDrop = (event: DragEvent<HTMLDivElement>) => {
    if (!isFileDrag(event)) return;
    event.preventDefault();
    event.stopPropagation();
    resetDragState();
    if (!ensureCanAddImages()) return;
    const files = Array.from(event.dataTransfer.files);
    const images = files.filter((file) => SUPPORTED_IMAGE_TYPES.has(file.type));
    if (images.length === 0) {
      toast.error("仅支持 PNG、JPEG、WebP 或 GIF 图片");
      return;
    }
    onFilesSelected(images);
  };

  return (
    <div
      className={cn(
        "relative rounded-2xl border border-input bg-background px-3 pb-2 pt-3 shadow-sm transition-shadow focus-within:border-ring focus-within:ring-[3px] focus-within:ring-ring/50",
        isDragging && "border-primary bg-primary/5 ring-[3px] ring-primary/20 focus-within:border-primary focus-within:ring-primary/20",
      )}
      onDragEnter={handleDragEnter}
      onDragOver={handleDragOver}
      onDragLeave={handleDragLeave}
      onDrop={handleDrop}
    >
      {isDragging && (
        <div className="pointer-events-none absolute inset-0 z-10 flex items-center justify-center rounded-2xl border-2 border-dashed border-primary bg-background/90 p-4 supports-backdrop-filter:backdrop-blur-sm">
          <div className="flex flex-col items-center gap-2 text-center text-primary">
            <ImagePlus className="size-7" />
            <span className="text-sm font-medium">松开鼠标添加图片</span>
            <span className="text-xs text-muted-foreground">支持 PNG、JPEG、WebP、GIF</span>
          </div>
        </div>
      )}
      {pendingImages.length > 0 && (
        <div className="mb-2 flex flex-wrap gap-2">
          {pendingImages.map((image, index) => (
            <div key={index} className="relative">
              <img src={image.dataUrl} alt={image.name} className="size-14 rounded border object-cover" />
              <button
                className="absolute -right-1.5 -top-1.5 rounded-full bg-destructive p-0.5 text-destructive-foreground"
                onClick={() => onRemoveImage(index)}
                title="移除"
              >
                <X className="size-3" />
              </button>
            </div>
          ))}
        </div>
      )}
      <textarea
        ref={textareaRef}
        value={input}
        onChange={(event) => onInputChange(event.target.value)}
        onPaste={(event) => {
          const images = Array.from(event.clipboardData.files).filter((file) => SUPPORTED_IMAGE_TYPES.has(file.type));
          if (images.length === 0) return;
          event.preventDefault();
          if (!ensureCanAddImages()) return;
          onFilesSelected(images);
        }}
        onKeyDown={(event) => {
          if (event.key === "Enter" && !event.shiftKey && !event.ctrlKey && !event.nativeEvent.isComposing) {
            event.preventDefault();
            onSend();
          }
        }}
        placeholder={isRunning ? "正在执行中..." : "输入消息..."}
        rows={1}
        autoFocus
        className="w-full resize-none bg-transparent px-1 py-1 text-sm outline-none placeholder:text-muted-foreground"
      />
      <div className="mt-1 flex items-center justify-between gap-2">
        <input
          ref={fileInputRef}
          type="file"
          accept={SUPPORTED_IMAGE_ACCEPT}
          multiple
          className="hidden"
          onChange={(event) => { onFilesSelected(event.target.files); event.target.value = ""; }}
        />
        <div className="flex min-w-0 flex-wrap items-center gap-1">
          <Tooltip>
            <TooltipTrigger asChild>
              <span>
                <Button
                  variant="ghost"
                  size="icon"
                  className="rounded-full text-muted-foreground"
                  disabled={!canVision || isRunning}
                  onClick={() => fileInputRef.current?.click()}
                >
                  <Plus className="size-4" />
                </Button>
              </span>
            </TooltipTrigger>
            <TooltipContent>{isRunning ? "执行中仅支持文本插嘴" : canVision ? "上传图片" : "当前模型不支持图片输入"}</TooltipContent>
          </Tooltip>
          {reasoningEffort && (
            <Select value={reasoningEffort} onValueChange={onReasoningEffortChange}>
              <SelectTrigger className="h-7 w-auto max-w-32 gap-1 rounded-full border-none bg-transparent px-2 text-xs text-muted-foreground shadow-none focus:ring-0 sm:max-w-none" title="思考强度">
                <Brain className="size-3.5" />
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                {effortOptions.map((effort) => (
                  <SelectItem key={effort} value={effort}>{effort}</SelectItem>
                ))}
              </SelectContent>
            </Select>
          )}
          <Select
            value={currentGuardrailPolicyId != null ? String(currentGuardrailPolicyId) : undefined}
            onValueChange={onPolicyChange}
          >
            <SelectTrigger className="h-7 w-auto max-w-32 gap-1 rounded-full border-none bg-transparent px-2 text-xs text-muted-foreground shadow-none focus:ring-0 sm:max-w-none">
              <Shield className="size-3.5" />
              <SelectValue placeholder="护栏策略" />
            </SelectTrigger>
            <SelectContent>
              {policies.map((policy) => (
                <SelectItem key={policy.id} value={String(policy.id)}>{policy.name}</SelectItem>
              ))}
            </SelectContent>
          </Select>
          {showContextUsage && (
            <ContextUsageGauge promptTokens={contextPromptTokens} contextLength={contextLength} />
          )}
        </div>
        {isRunning && !input.trim() ? (
          <Button variant="destructive" size="icon" className="rounded-full" onClick={onStop} disabled={stopping} title="停止执行">
            {stopping ? <Loader2 className="size-4 animate-spin" /> : <Square className="size-3.5" fill="currentColor" />}
          </Button>
        ) : (
          <Button size="icon" className="rounded-full" onClick={onSend} disabled={!input.trim() && pendingImages.length === 0} title={isRunning ? "发送插嘴" : "发送"}>
            <ArrowUp className="size-4" />
          </Button>
        )}
      </div>
    </div>
  );
}
