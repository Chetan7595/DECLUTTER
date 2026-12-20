import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { ChevronRight, ExternalLink, Folder, Files as FilesIcon } from "lucide-react";
import { api, FolderEntry, FolderView } from "../api";
import { useStore } from "../store";
import { Bar, PageHeader, useUI } from "../components/ui";
import NeedScan from "../components/NeedScan";
import { bytes, num } from "../format";
import type { Page } from "../App";
import { OPEN_IN } from "../platform";

const PALETTE = ["#3b82f6", "#10b981", "#f59e0b", "#8b5cf6", "#ef4444", "#06b6d4", "#ec4899", "#84cc16", "#f97316", "#6366f1"];

interface Rect { x: number; y: number; w: number; h: number; item: FolderEntry; i: number }

/** Squarified treemap layout: keeps boxes close to square so labels fit. */
function squarify(items: FolderEntry[], W: number, H: number): Rect[] {
  const total = items.reduce((a, b) => a + b.size, 0);
  if (!total || W <= 0 || H <= 0) return [];
  const scale = (W * H) / total;
  const nodes = items.map((item, i) => ({ item, i, area: item.size * scale }));
  const out: Rect[] = [];
  let x = 0, y = 0, w = W, h = H;
  let row: typeof nodes = [];
  const worst = (r: typeof nodes, side: number) => {
    const s = r.reduce((a, n) => a + n.area, 0);
    const max = Math.max(...r.map((n) => n.area));
    const min = Math.min(...r.map((n) => n.area));
    return Math.max((side * side * max) / (s * s), (s * s) / (side * side * min));
  };
  const layoutRow = (r: typeof nodes) => {
    const s = r.reduce((a, n) => a + n.area, 0);
    if (w >= h) {
      const rw = s / h;
      let cy = y;
      for (const n of r) { const nh = n.area / rw; out.push({ x, y: cy, w: rw, h: nh, item: n.item, i: n.i }); cy += nh; }
      x += rw; w -= rw;
    } else {
      const rh = s / w;
      let cx = x;
      for (const n of r) { const nw = n.area / rh; out.push({ x: cx, y, w: nw, h: rh, item: n.item, i: n.i }); cx += nw; }
      y += rh; h -= rh;
    }
  };
  for (const n of nodes) {
    const side = Math.min(w, h);
    if (row.length === 0 || worst([...row, n], side) <= worst(row, side)) row.push(n);
    else { layoutRow(row); row = [n]; }
  }
  if (row.length) layoutRow(row);
  return out;
}

export default function SpaceMap({ go }: { go: (p: Page) => void }) {
  const { summary, version } = useStore();
  const { toast } = useUI();
  const [trail, setTrail] = useState<FolderView[]>([]);
  const [hover, setHover] = useState<FolderEntry | null>(null);
  const box = useRef<HTMLDivElement>(null);
  const [size, setSize] = useState({ w: 0, h: 0 });

  useEffect(() => {
    if (!summary) return;
    const current = trail[trail.length - 1];
    api.folder(current?.path).then((v) => setTrail((t) => (t.length ? [...t.slice(0, -1), v] : [v]))).catch(() => api.folder().then((v) => setTrail([v])));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [summary, version]);

  useLayoutEffect(() => {
    const el = box.current;
    if (!el) return;
    const ro = new ResizeObserver(() => setSize({ w: el.clientWidth, h: el.clientHeight }));
    ro.observe(el);
    return () => ro.disconnect();
  }, [trail.length > 0]);

  if (!summary) return <NeedScan go={go} />;
  const view = trail[trail.length - 1];

  const open = async (e: FolderEntry) => {
    if (!e.isDir) return api.showInExplorer(e.path).catch((err) => toast("error", String(err)));
    try {
      const v = await api.folder(e.path);
      setTrail((t) => [...t, v]);
      setHover(null);
    } catch (err) {
      toast("error", String(err));
    }
  };

  const shown = view ? view.entries.filter((e) => e.size > 0).slice(0, 60) : [];
  const rects = squarify(shown, size.w, size.h);

  return (
    <div className="animate-rise">
      <PageHeader
        title="Space map"
        subtitle="Bigger boxes are bigger folders. Click a box to look inside."
        actions={
          view && (
            <button className="btn-ghost" onClick={() => api.showInExplorer(view.path)}>
              <ExternalLink size={15} /> {OPEN_IN}
            </button>
          )
        }
      />

      <div className="flex items-center gap-1 text-sm mb-3 flex-wrap">
        {trail.map((t, i) => (
          <span key={t.path} className="flex items-center gap-1">
            {i > 0 && <ChevronRight size={14} className="text-muted" />}
            <button
              onClick={() => setTrail(trail.slice(0, i + 1))}
              className={`px-2 py-1 rounded-md hover:bg-card ${i === trail.length - 1 ? "font-semibold" : "text-muted"}`}
            >
              {i === 0 ? t.path : t.name}
            </button>
          </span>
        ))}
        {view && <span className="ml-auto text-muted">{bytes(view.size)} · {num(view.files)} files</span>}
      </div>

      <div ref={box} className="card relative h-[430px] overflow-hidden p-0">
        {rects.map((r) => {
          const color = r.item.isDir ? PALETTE[r.i % PALETTE.length] : "#94a3b8";
          const big = r.w > 90 && r.h > 44;
          return (
            <button
              key={r.item.path + r.item.isDir}
              onClick={() => open(r.item)}
              onMouseEnter={() => setHover(r.item)}
              onMouseLeave={() => setHover(null)}
              className="absolute p-[2px] transition-[left,top,width,height] duration-500"
              style={{ left: r.x, top: r.y, width: r.w, height: r.h }}
            >
              <div
                className="w-full h-full rounded-lg text-left px-2.5 py-2 overflow-hidden text-white hover:brightness-110 transition"
                style={{ background: `linear-gradient(135deg, ${color}, ${color}cc)` }}
              >
                {big && (
                  <>
                    <div className="font-medium text-sm truncate drop-shadow-sm">{r.item.name}</div>
                    <div className="text-xs opacity-85">{bytes(r.item.size)}</div>
                  </>
                )}
              </div>
            </button>
          );
        })}
        {view && rects.length === 0 && <div className="absolute inset-0 grid place-items-center text-muted">This folder is empty.</div>}
        {hover && (
          <div className="absolute bottom-3 left-3 card px-3 py-2 text-sm shadow-lg pointer-events-none">
            <span className="font-medium">{hover.name}</span> · {bytes(hover.size)} · {num(hover.files)} files
          </div>
        )}
      </div>

      {view && (
        <div className="card mt-6 divide-y divide-line">
          {shown.map((e, i) => (
            <button key={e.path + e.isDir} onClick={() => open(e)} className="w-full flex items-center gap-4 px-5 py-3 hover:bg-panel text-left first:rounded-t-2xl last:rounded-b-2xl">
              <div className="w-8 h-8 rounded-lg grid place-items-center shrink-0" style={{ background: `${e.isDir ? PALETTE[i % PALETTE.length] : "#94a3b8"}22` }}>
                {e.isDir ? <Folder size={16} style={{ color: PALETTE[i % PALETTE.length] }} /> : <FilesIcon size={16} className="text-muted" />}
              </div>
              <div className="flex-1 min-w-0">
                <div className="truncate">{e.name}</div>
                <Bar value={view.size ? e.size / view.size : 0} className="mt-1.5 h-1" color={e.isDir ? PALETTE[i % PALETTE.length] : "#94a3b8"} />
              </div>
              <div className="text-right w-28 shrink-0">
                <div className="tabular-nums font-medium">{bytes(e.size)}</div>
                <div className="text-xs text-muted">{view.size ? ((e.size / view.size) * 100).toFixed(1) : 0}%</div>
              </div>
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
