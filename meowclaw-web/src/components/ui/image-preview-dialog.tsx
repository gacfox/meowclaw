import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";

export interface ImagePreviewItem {
  url: string;
  name: string;
}

interface ImagePreviewDialogProps {
  image: ImagePreviewItem | null;
  onClose: () => void;
}

export function ImagePreviewDialog({ image, onClose }: ImagePreviewDialogProps) {
  return (
    <Dialog open={image !== null} onOpenChange={(open) => { if (!open) onClose(); }}>
      <DialogContent className="flex max-h-[90vh] flex-col overflow-hidden sm:max-w-6xl">
        <DialogHeader>
          <DialogTitle className="break-all pr-8">{image?.name || "图片预览"}</DialogTitle>
        </DialogHeader>
        <div className="flex min-h-0 flex-1 justify-center overflow-auto rounded-lg bg-muted/20 p-2">
          {image && (
            <img
              src={image.url}
              alt={image.name}
              className="m-auto max-h-[70dvh] max-w-full rounded object-contain"
            />
          )}
        </div>
      </DialogContent>
    </Dialog>
  );
}
