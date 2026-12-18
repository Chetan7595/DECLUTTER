import { useState } from "react";
import { Loader2, Trash2 } from "lucide-react";
import { api } from "../api";
import { useStore } from "../store";
import { useUI } from "./ui";
import { bytes, num } from "../format";

/** Floating bar that sends the selected files to the Recycle Bin after a confirmation. */
export default function RecycleBar({
  paths,
  size,
  action,
  onDone,
}: {
  paths: string[];
  size: number;
  action: string;
  onDone: () => void;
}) {
  const { confirm, toast } = useUI();
  const { changed } = useStore();
  const [busy, setBusy] = useState(false);
  if (!paths.length) return null;

  const go = async () => {
    const ok = await confirm({
      title: `Move ${num(paths.length)} file${paths.length > 1 ? "s" : ""} to the Recycle Bin?`,
      body: (
        <>
          This frees about <b className="text-ink">{bytes(size)}</b> once the Recycle Bin is emptied. Until then you can restore any of them from the Recycle Bin.
        </>
      ),
      confirm: "Move to Recycle Bin",
    });
    if (!ok) return;
    setBusy(true);
    try {
      const r = await api.recycle(paths, action);
      toast(
        r.failed ? "info" : "ok",
        `Moved ${num(r.removed)} files (${bytes(r.freed)}) to the Recycle Bin.${r.failed ? ` ${num(r.failed)} couldn't be moved (in use or protected).` : ""}`,
      );
      onDone();
      changed();
    } catch (e) {
      toast("error", String(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="fixed bottom-6 left-[250px] right-0 flex justify-center pointer-events-none z-40">
      <div className="card shadow-2xl px-5 py-3 flex items-center gap-5 pointer-events-auto animate-rise">
        <div>
          <div className="text-xs text-muted">{num(paths.length)} selected</div>
          <div className="font-semibold tabular-nums">{bytes(size)}</div>
        </div>
        <button className="btn-primary h-10 px-5" onClick={go} disabled={busy}>
          {busy ? <Loader2 size={16} className="animate-spin" /> : <Trash2 size={16} />}
          {busy ? "Moving…" : "Move to Recycle Bin"}
        </button>
      </div>
    </div>
  );
}
