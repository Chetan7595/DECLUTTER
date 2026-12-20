import { useCallback, useEffect, useMemo, useState } from "react";
import { Copy, FolderOpen, Loader2, Search, Square } from "lucide-react";
import { api, FileItem, on } from "../api";
import { useStore } from "../store";
import { Bar, Checkbox, Empty, PageHeader, useUI } from "../components/ui";
import NeedScan from "../components/NeedScan";
import RecycleBar from "../components/RecycleBar";
import CloudTag from "../components/CloudTag";
import { ago, bytes, num } from "../format";
import type { Page } from "../App";
import BeforeAfter from "../components/BeforeAfter";
import { PreviewButton, PreviewModal, PreviewTarget } from "../components/Preview";
import { SHOW_IN } from "../platform";

// Kept between page visits so results aren't lost when switching tabs.
let cached: { root: string; groups: FileItem[][] } | null = null;

/** Suggest keeping the oldest copy (usually the original) and selecting the rest. */
function suggest(groups: FileItem[][]): Set<string> {
  const s = new Set<string>();
  for (const g of groups) {
    // Keep a copy that's in OneDrive (deleting that one would remove it from the cloud too),
    // then the oldest, then the one with the shortest path.
    const keep = [...g].sort(
      (a, b) => Number(b.inCloud) - Number(a.inCloud) || a.modified - b.modified || a.path.length - b.path.length,
    )[0];
    g.forEach((f) => f.path !== keep.path && s.add(f.path));
  }
  return s;
}

export default function Duplicates({ go }: { go: (p: Page) => void }) {
  const { summary, scanning, cancel } = useStore();
  const { toast } = useUI();
  const [groups, setGroups] = useState<FileItem[][] | null>(cached && cached.root === summary?.root ? cached.groups : null);
  const [preview, setPreview] = useState<PreviewTarget | null>(null);
  const closePreview = useCallback(() => setPreview(null), []);
  const [sel, setSel] = useState<Set<string>>(() => (groups ? suggest(groups) : new Set()));
  const [running, setRunning] = useState(false);
  const [prog, setProg] = useState<[number, number]>([0, 0]);

  useEffect(() => {
    const off = on<[number, number]>("dup-progress", setProg);
    return () => {
      off.then((f) => f());
    };
  }, []);

  const wasted = useMemo(() => (groups ?? []).reduce((a, g) => a + g[0].size * (g.length - 1), 0), [groups]);
  const selSize = useMemo(() => (groups ?? []).flat().filter((f) => sel.has(f.path)).reduce((a, f) => a + f.size, 0), [groups, sel]);

  if (!summary) return <NeedScan go={go} />;

  const run = async () => {
    setRunning(true);
    setProg([0, 0]);
    try {
      const g = await api.duplicates();
      cached = { root: summary.root, groups: g };
      setGroups(g);
      setSel(suggest(g));
    } catch (e) {
      toast("error", String(e));
    } finally {
      setRunning(false);
    }
  };

  const toggle = (group: FileItem[], p: string, v: boolean) => {
    const s = new Set(sel);
    if (v) {
      // Never let every copy in a group be selected: one must stay.
      if (group.filter((f) => f.path !== p).every((f) => s.has(f.path))) {
        toast("info", "At least one copy of each file is kept.");
        return;
      }
      s.add(p);
    } else s.delete(p);
    setSel(s);
  };

  const afterDelete = () => {
    const g = (groups ?? []).map((grp) => grp.filter((f) => !sel.has(f.path))).filter((grp) => grp.length > 1);
    cached = { root: summary.root, groups: g };
    setGroups(g);
    setSel(new Set());
  };

  return (
    <div className="animate-rise pb-24">
      <PageHeader
        title="Duplicate files"
        subtitle="Files with exactly the same contents, compared byte for byte, not by name."
        actions={
          groups && !running && (
            <button className="btn-ghost" onClick={run} disabled={scanning}>
              <Search size={15} /> Search again
            </button>
          )
        }
      />

      <BeforeAfter recycleNote />
      <PreviewModal target={preview} onClose={closePreview} />

      {running ? (
        <div className="card p-8">
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-3">
              <Loader2 className="animate-spin text-accent" size={22} />
              <div>
                <div className="font-semibold">Comparing files…</div>
                <div className="text-sm text-muted">Only files with matching sizes are read, so this is quicker than it sounds.</div>
              </div>
            </div>
            <button className="btn-ghost" onClick={cancel}>
              <Square size={14} /> Stop
            </button>
          </div>
          <Bar value={prog[1] ? prog[0] / prog[1] : 0} className="mt-6 h-2.5" />
          <div className="text-sm text-muted mt-2">{prog[1] ? `${bytes(prog[0])} of ${bytes(prog[1])} checked` : "Getting ready…"}</div>
        </div>
      ) : !groups ? (
        <Empty icon={<Copy size={26} />} title="Find copies of the same file">
          Checks every file of 1 MB or more from your last scan of {summary.root}.
          <div>
            <button className="btn-primary mt-5" onClick={run} disabled={scanning}>
              <Search size={15} /> Find duplicates
            </button>
          </div>
        </Empty>
      ) : groups.length === 0 ? (
        <Empty icon={<Copy size={26} />} title="No duplicates found">
          Every file of 1 MB or more on {summary.root} is unique.
        </Empty>
      ) : (
        <>
          <div className="card p-5 mb-5 flex items-center gap-8">
            <div>
              <div className="text-xs text-muted">Wasted by copies</div>
              <div className="text-2xl font-semibold">{bytes(wasted)}</div>
            </div>
            <div>
              <div className="text-xs text-muted">Groups</div>
              <div className="text-2xl font-semibold">{num(groups.length)}</div>
            </div>
            <div className="text-sm text-muted flex-1">
              We pre-selected every copy except the oldest one in each group. Change it however you like.
            </div>
          </div>
          <div className="flex flex-col gap-4">
            {groups.slice(0, 300).map((g) => (
              <div key={g[0].path} className="card overflow-hidden">
                <div className="flex items-center justify-between px-5 py-3 bg-panel border-b border-line">
                  <div className="font-medium truncate">{g[0].name}</div>
                  <div className="text-sm text-muted shrink-0 ml-4">
                    {g.length} copies × {bytes(g[0].size)}
                  </div>
                </div>
                {g.map((f) => (
                  <div
                    key={f.path}
                    onClick={() => toggle(g, f.path, !sel.has(f.path))}
                    className={`flex items-center gap-4 px-5 py-2.5 cursor-pointer border-b border-line last:border-0 transition ${sel.has(f.path) ? "bg-accent/[.07]" : "hover:bg-panel/60"}`}
                  >
                    <Checkbox checked={sel.has(f.path)} onChange={(v) => toggle(g, f.path, v)} />
                    <div className="flex-1 min-w-0">
                      <div className="flex items-center gap-2 min-w-0">
                        <span className="truncate text-sm">{f.folder}</span>
                        {f.inCloud && <CloudTag />}
                      </div>
                      <div className="text-xs text-muted">changed {ago(f.modified)}</div>
                    </div>
                    {!sel.has(f.path) && <span className="chip bg-good/10 text-good">Keep</span>}
                    <PreviewButton onClick={() => setPreview({ path: f.path, name: f.name, size: f.size })} />
                    <button
                      title={SHOW_IN}
                      className="w-8 h-8 rounded-md grid place-items-center text-muted hover:text-accent hover:bg-card"
                      onClick={(e) => {
                        e.stopPropagation();
                        api.showInExplorer(f.path);
                      }}
                    >
                      <FolderOpen size={16} />
                    </button>
                  </div>
                ))}
              </div>
            ))}
          </div>
        </>
      )}

      <RecycleBar
        paths={[...sel]}
        size={selSize}
        cloud={(groups ?? []).flat().filter((f) => sel.has(f.path) && f.inCloud).length}
        action="Duplicate copies"
        onDone={afterDelete}
      />
    </div>
  );
}
