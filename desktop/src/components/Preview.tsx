import { useEffect, useState } from "react";
import { Eye, FolderOpen, Loader2, X } from "lucide-react";
import { api, Preview as PreviewData } from "../api";
import { bytes } from "../format";

export interface PreviewTarget {
  path: string;
  name: string;
  size: number;
}

/** Small eye button for list rows. */
export function PreviewButton({ onClick }: { onClick: () => void }) {
  return (
    <button
      title="Preview"
      className="w-8 h-8 rounded-md grid place-items-center text-muted hover:text-accent hover:bg-card"
      onClick={(e) => {
        e.stopPropagation();
        onClick();
      }}
    >
      <Eye size={16} />
    </button>
  );
}

/** Read-only preview of a picture or the start of a text file. Esc or a click outside closes it. */
export function PreviewModal({ target, onClose }: { target: PreviewTarget | null; onClose: () => void }) {
  const [data, setData] = useState<PreviewData | null>(null);

  useEffect(() => {
    setData(null);
    if (!target) return;
    let live = true;
    api
      .preview(target.path)
      .then((d) => live && setData(d))
      .catch((e) => live && setData({ kind: "none", reason: String(e) }));
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", onKey);
    return () => {
      live = false;
      window.removeEventListener("keydown", onKey);
    };
  }, [target, onClose]);

  if (!target) return null;
  return (
    <div className="fixed inset-0 z-50 bg-black/50 backdrop-blur-[2px] grid place-items-center p-8" onClick={onClose}>
      <div className="card w-full max-w-3xl max-h-full flex flex-col shadow-2xl animate-rise" onClick={(e) => e.stopPropagation()}>
        <div className="flex items-center gap-3 px-5 h-14 border-b border-line">
          <div className="min-w-0 flex-1">
            <div className="font-semibold truncate">{target.name}</div>
            <div className="text-xs text-muted truncate">
              {bytes(target.size)} · {target.path}
            </div>
          </div>
          <button className="btn-ghost h-8 px-3" onClick={() => api.showInExplorer(target.path)}>
            <FolderOpen size={15} /> Show in folder
          </button>
          <button className="w-8 h-8 rounded-md grid place-items-center text-muted hover:bg-panel" title="Close" onClick={onClose}>
            <X size={18} />
          </button>
        </div>
        <div className="p-5 overflow-auto min-h-[200px] grid place-items-center">
          {!data ? (
            <Loader2 className="animate-spin text-muted" />
          ) : data.kind === "image" ? (
            <img src={data.dataUrl} alt={target.name} className="max-h-[65vh] max-w-full rounded-lg object-contain" />
          ) : data.kind === "text" ? (
            <pre className="w-full text-xs font-mono whitespace-pre-wrap break-words text-ink/90 max-h-[65vh] overflow-auto">
              {data.text}
              {data.truncated && "\n…"}
            </pre>
          ) : (
            <div className="text-muted text-sm text-center">{data.reason}</div>
          )}
        </div>
      </div>
    </div>
  );
}
