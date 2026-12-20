import { useEffect, useState } from "react";
import { History as HistoryIcon, Sparkles, Trash2, Undo2 } from "lucide-react";
import { api, HistoryEntry } from "../api";
import { useStore } from "../store";
import { Empty, PageHeader } from "../components/ui";
import { bytes, date, num } from "../format";
import { BIN } from "../platform";

export default function History() {
  const { version } = useStore();
  const [items, setItems] = useState<HistoryEntry[] | null>(null);
  useEffect(() => {
    api.history().then(setItems);
  }, [version]);

  const freed = items?.reduce((a, i) => a + i.bytes, 0) ?? 0;

  return (
    <div className="animate-rise">
      <PageHeader
        title="History"
        subtitle={`Everything Declutter has removed. Files sent to the ${BIN} can be restored from there.`}
        actions={
          <button className="btn-ghost" onClick={() => api.openRecycleBin()}>
            <Undo2 size={15} /> Open {BIN}
          </button>
        }
      />
      {items && items.length > 0 && (
        <div className="card p-5 mb-5 flex gap-10">
          <div>
            <div className="text-xs text-muted">Total cleaned</div>
            <div className="text-2xl font-semibold">{bytes(freed)}</div>
          </div>
          <div>
            <div className="text-xs text-muted">Files</div>
            <div className="text-2xl font-semibold">{num(items.reduce((a, i) => a + i.files, 0))}</div>
          </div>
          <div>
            <div className="text-xs text-muted">Cleanups</div>
            <div className="text-2xl font-semibold">{num(items.length)}</div>
          </div>
        </div>
      )}
      {items && items.length === 0 ? (
        <Empty icon={<HistoryIcon size={26} />} title="Nothing cleaned yet">
          When you remove files, each cleanup is listed here.
        </Empty>
      ) : (
        <div className="card divide-y divide-line">
          {items?.map((i) => (
            <div key={i.time + i.action} className="flex items-center gap-4 px-5 py-4">
              <div className={`w-10 h-10 rounded-xl grid place-items-center ${i.toRecycleBin ? "bg-good/10 text-good" : "bg-accent/10 text-accent"}`}>
                {i.toRecycleBin ? <Trash2 size={18} /> : <Sparkles size={18} />}
              </div>
              <div className="flex-1 min-w-0">
                <div className="font-medium truncate">{i.action}</div>
                <div className="text-sm text-muted">
                  {date(i.time)} · {num(i.files)} files{i.failed ? ` · ${num(i.failed)} skipped` : ""}
                  {i.toRecycleBin ? ` · in ${BIN}` : ""}
                </div>
              </div>
              <div className="font-semibold tabular-nums">{bytes(i.bytes)}</div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
