import { useState } from "react";
import { X } from "lucide-react";
import { useStore } from "../store";
import { bytes } from "../format";
import { BIN } from "../platform";

/**
 * Free space before and after the last removal made on this page. Shows only
 * changes made after the page opened, and only for drives whose space changed.
 */
export default function BeforeAfter({ recycleNote = false }: { recycleNote?: boolean }) {
  const { lastChange } = useStore();
  const [openedAt] = useState(Date.now());
  const [closedAt, setClosedAt] = useState(0);
  if (!lastChange || lastChange.at < openedAt || lastChange.at <= closedAt) return null;

  const rows = lastChange.after
    .map((a) => ({ after: a, before: lastChange.before.find((b) => b.mount === a.mount) }))
    .filter((r) => r.before && r.after.free !== r.before.free && !r.after.removable);
  const gained = rows.reduce((sum, r) => sum + Math.max(0, r.after.free - r.before!.free), 0);

  return (
    <div className="card p-5 mb-5 animate-rise">
      <div className="flex items-start justify-between">
        <div>
          <div className="font-semibold">Free space</div>
          <div className={`text-sm ${gained > 0 ? "text-good" : "text-muted"}`}>
            {gained > 0 ? `${bytes(gained)} more free than before` : "Free space didn't change."}
            {recycleNote && ` Files in the ${BIN} still use space until you empty it.`}
          </div>
        </div>
        <button className="w-8 h-8 rounded-md grid place-items-center text-muted hover:bg-panel" title="Close" onClick={() => setClosedAt(Date.now())}>
          <X size={16} />
        </button>
      </div>
      {rows.map(({ before, after }) => (
        <div key={after.mount} className="mt-4">
          <div className="text-sm font-medium mb-1.5">{after.mount.replace(/\\$/, "")}</div>
          {[
            ["Before", before!.free, "rgb(var(--muted))"],
            ["After", after.free, "rgb(var(--good))"],
          ].map(([name, free, color]) => (
            <div key={name as string} className="grid grid-cols-[56px_1fr_120px] items-center gap-3 text-sm mt-1">
              <span className="text-muted">{name}</span>
              <div className="h-2.5 rounded-full bg-line overflow-hidden">
                <div className="h-full rounded-full" style={{ width: `${((free as number) / after.total) * 100}%`, background: color as string }} />
              </div>
              <span className="tabular-nums font-medium">{bytes(free as number)} free</span>
            </div>
          ))}
        </div>
      ))}
    </div>
  );
}
