import { useCallback, useEffect, useMemo, useState } from "react";
import { FolderOpen, Search } from "lucide-react";
import { api, FileItem } from "../api";
import { useStore } from "../store";
import { Checkbox, Empty, PageHeader } from "../components/ui";
import NeedScan from "../components/NeedScan";
import RecycleBar from "../components/RecycleBar";
import CloudTag from "../components/CloudTag";
import { ago, bytes, CATEGORY_COLORS, CATEGORY_SHORT, num } from "../format";
import type { Page } from "../App";
import BeforeAfter from "../components/BeforeAfter";
import { PreviewButton, PreviewModal, PreviewTarget } from "../components/Preview";
import { SHOW_IN, isLinux } from "../platform";

const MB = 1024 * 1024;
const AGES = [
  [90, "3 months"],
  [182, "6 months"],
  [365, "1 year"],
  [730, "2 years"],
] as const;
const SIZES = [
  [1 * MB, "1 MB"],
  [10 * MB, "10 MB"],
  [100 * MB, "100 MB"],
  [1024 * MB, "1 GB"],
] as const;

export default function Files({ go }: { go: (p: Page) => void }) {
  const { summary, version } = useStore();
  const [mode, setMode] = useState<"unused" | "large">("unused");
  const [days, setDays] = useState(182);
  const [minSize, setMinSize] = useState(10 * MB);
  const [cat, setCat] = useState<number | null>(null);
  const [search, setSearch] = useState("");
  const [rows, setRows] = useState<FileItem[]>([]);
  const [sel, setSel] = useState<Set<string>>(new Set());
  const [preview, setPreview] = useState<PreviewTarget | null>(null);
  const closePreview = useCallback(() => setPreview(null), []);

  useEffect(() => {
    if (!summary) return;
    const t = setTimeout(() => {
      api
        .files({ minSize, unusedDays: mode === "unused" ? days : null, category: cat, search: search || null, limit: 500 })
        .then((r) => {
          setRows(r);
          setSel((s) => new Set([...s].filter((p) => r.some((x) => x.path === p))));
        });
    }, 150);
    return () => clearTimeout(t);
  }, [summary, version, mode, days, minSize, cat, search]);

  const total = useMemo(() => rows.reduce((a, r) => a + r.size, 0), [rows]);
  const selSize = useMemo(() => rows.filter((r) => sel.has(r.path)).reduce((a, r) => a + r.size, 0), [rows, sel]);

  if (!summary) return <NeedScan go={go} />;

  const toggle = (p: string, v: boolean) => {
    const s = new Set(sel);
    v ? s.add(p) : s.delete(p);
    setSel(s);
  };
  const allOn = rows.length > 0 && rows.every((r) => sel.has(r.path));

  return (
    <div className="animate-rise pb-24">
      <PageHeader
        title="Large & unused files"
        subtitle={
          isLinux
            ? "Your own files only. The system, installed software, app data and hidden files are never listed."
            : "Your own files only. Windows, program folders and app data are never listed."
        }
      />

      <BeforeAfter recycleNote />
      <PreviewModal target={preview} onClose={closePreview} />

      <div className="flex items-center gap-3 flex-wrap mb-4">
        <div className="flex p-1 rounded-lg bg-card border border-line">
          {(["unused", "large"] as const).map((m) => (
            <button
              key={m}
              onClick={() => setMode(m)}
              className={`h-7 px-3 rounded-md text-sm transition ${mode === m ? "bg-accent text-white dark:text-black font-medium" : "text-muted hover:text-ink"}`}
            >
              {m === "unused" ? "Not used lately" : "Largest"}
            </button>
          ))}
        </div>
        {mode === "unused" && (
          <select className="input" value={days} onChange={(e) => setDays(+e.target.value)}>
            {AGES.map(([d, l]) => (
              <option key={d} value={d}>Not used for {l}+</option>
            ))}
          </select>
        )}
        <select className="input" value={minSize} onChange={(e) => setMinSize(+e.target.value)}>
          {SIZES.map(([s, l]) => (
            <option key={s} value={s}>At least {l}</option>
          ))}
        </select>
        <select className="input" value={cat ?? ""} onChange={(e) => setCat(e.target.value === "" ? null : +e.target.value)}>
          <option value="">All types</option>
          {CATEGORY_SHORT.slice(0, 7).concat("Other").map((n, i) => (
            <option key={n} value={i === 7 ? 8 : i}>{n}</option>
          ))}
        </select>
        <div className="relative flex-1 min-w-[180px]">
          <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-muted" />
          <input className="input w-full pl-9" placeholder="Search name or folder" value={search} onChange={(e) => setSearch(e.target.value)} />
        </div>
      </div>

      <div className="text-sm text-muted mb-3">
        {num(rows.length)} files{rows.length === 500 ? " (showing the first 500)" : ""} · {bytes(total)}
        {mode === "unused" && " · \"Last used\" is the later of when the file was last opened or changed."}
      </div>

      {rows.length === 0 ? (
        <Empty icon={<FolderOpen size={26} />} title="Nothing here">
          No files match these filters. Try a shorter time or a smaller size.
        </Empty>
      ) : (
        <div className="card overflow-hidden">
          <div className="grid grid-cols-[36px_1fr_110px_100px_130px_72px] items-center gap-3 px-4 h-10 text-xs font-medium text-muted border-b border-line bg-panel">
            <Checkbox checked={allOn} onChange={(v) => setSel(v ? new Set(rows.map((r) => r.path)) : new Set())} />
            <span>Name</span>
            <span>Type</span>
            <span className="text-right">Size</span>
            <span>Last used</span>
            <span />
          </div>
          <div className="max-h-[calc(100vh-330px)] overflow-y-auto divide-y divide-line">
            {rows.map((r) => (
              <div
                key={r.path}
                onClick={() => toggle(r.path, !sel.has(r.path))}
                className={`grid grid-cols-[36px_1fr_110px_100px_130px_72px] items-center gap-3 px-4 py-2.5 cursor-pointer transition ${
                  sel.has(r.path) ? "bg-accent/[.07]" : "hover:bg-panel/70"
                }`}
              >
                <Checkbox checked={sel.has(r.path)} onChange={(v) => toggle(r.path, v)} />
                <div className="min-w-0">
                  <div className="flex items-center gap-2 min-w-0">
                    <span className="truncate">{r.name}</span>
                    {r.inCloud && <CloudTag />}
                  </div>
                  <div className="truncate text-xs text-muted">{r.folder}</div>
                </div>
                <span>
                  <span className="chip" style={{ background: `${CATEGORY_COLORS[r.category]}1f`, color: CATEGORY_COLORS[r.category] }}>
                    {CATEGORY_SHORT[r.category]}
                  </span>
                </span>
                <span className="text-right tabular-nums font-medium">{bytes(r.size)}</span>
                <span className="text-sm text-muted">{ago(r.lastUsed)}</span>
                <span className="flex">
                  <PreviewButton onClick={() => setPreview({ path: r.path, name: r.name, size: r.size })} />
                  <button
                    title={SHOW_IN}
                    className="w-8 h-8 rounded-md grid place-items-center text-muted hover:text-accent hover:bg-card"
                    onClick={(e) => {
                      e.stopPropagation();
                      api.showInExplorer(r.path);
                    }}
                  >
                    <FolderOpen size={16} />
                  </button>
                </span>
              </div>
            ))}
          </div>
        </div>
      )}

      <RecycleBar
        paths={[...sel]}
        size={selSize}
        cloud={rows.filter((r) => sel.has(r.path) && r.inCloud).length}
        action={mode === "unused" ? "Unused files" : "Large files"}
        onDone={() => setSel(new Set())}
      />
    </div>
  );
}
