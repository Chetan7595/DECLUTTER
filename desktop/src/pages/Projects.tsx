import { useEffect, useMemo, useState } from "react";
import { Braces, FolderMinus, FolderOpen, Loader2, RefreshCw, Trash2 } from "lucide-react";
import { api, CleanResult, DevFolder, EmptyFolder } from "../api";
import { useStore } from "../store";
import { Checkbox, Empty, PageHeader, useUI } from "../components/ui";
import NeedScan from "../components/NeedScan";
import { ago, bytes, num } from "../format";
import type { Page } from "../App";
import BeforeAfter from "../components/BeforeAfter";
import { BIN, SHOW_IN } from "../platform";

type Tab = "build" | "empty";
const IDLE_DAYS = 90;
const DAY = 86_400;

export default function Projects({ go }: { go: (p: Page) => void }) {
  const { summary, version, changed } = useStore();
  const { confirm, toast } = useUI();
  const [tab, setTab] = useState<Tab>("build");
  const [dev, setDev] = useState<DevFolder[] | null>(null);
  const [empty, setEmpty] = useState<EmptyFolder[] | null>(null);
  const [sel, setSel] = useState<Set<string>>(new Set());
  const [idleOnly, setIdleOnly] = useState(true);
  const [busy, setBusy] = useState(false);

  const load = () => {
    if (!summary) return;
    setDev(null);
    setEmpty(null);
    setSel(new Set());
    api.devFolders().then(setDev).catch((e) => toast("error", String(e)));
    api.emptyFolders().then(setEmpty).catch((e) => toast("error", String(e)));
  };
  useEffect(load, [summary?.finishedAt, version]);

  const now = Date.now() / 1000;
  const isIdle = (f: DevFolder) => now - f.lastActivity >= IDLE_DAYS * DAY;
  const shownDev = useMemo(() => (dev ?? []).filter((f) => !idleOnly || isIdle(f)), [dev, idleOnly]);
  const devSelected = (dev ?? []).filter((f) => sel.has(f.path));
  const emptySelected = (empty ?? []).filter((f) => sel.has(f.path));

  if (!summary) return <NeedScan go={go} />;

  const toggle = (path: string, v: boolean) => {
    const s = new Set(sel);
    v ? s.add(path) : s.delete(path);
    setSel(s);
  };
  const switchTab = (t: Tab) => {
    setTab(t);
    setSel(new Set());
  };

  const report = (r: CleanResult, what: string) => {
    toast(
      r.failed ? "info" : "ok",
      `${what}${r.failed ? ` ${num(r.failed)} couldn't be removed (in use, or no longer matched the safety checks).` : ""}`,
    );
    changed();
  };

  const removeDev = async () => {
    const size = devSelected.reduce((a, f) => a + f.size, 0);
    const tools = [...new Set(devSelected.map((f) => f.restore))];
    const ok = await confirm({
      title: `Delete ${num(devSelected.length)} build folder${devSelected.length > 1 ? "s" : ""} (${bytes(size)})?`,
      body: (
        <>
          They are deleted directly, not moved to the {BIN}. Your source code is not touched.
          <p className="mt-2">To get them back, run {tools.join(", ")} in the project.</p>
        </>
      ),
      confirm: "Delete build folders",
      danger: true,
    });
    if (!ok) return;
    setBusy(true);
    try {
      const r = await api.removeDevFolders(devSelected.map((f) => f.path));
      report(r, `Freed ${bytes(r.freed)} from ${num(r.removed)} build folder${r.removed === 1 ? "" : "s"}.`);
    } catch (e) {
      toast("error", String(e));
    } finally {
      setBusy(false);
    }
  };

  const removeEmpty = async () => {
    const ok = await confirm({
      title: `Move ${num(emptySelected.length)} empty folder${emptySelected.length > 1 ? "s" : ""} to the ${BIN}?`,
      body: "Each folder is checked again first. Anything that isn't empty any more is left alone.",
      confirm: `Move to ${BIN}`,
    });
    if (!ok) return;
    setBusy(true);
    try {
      const r = await api.removeEmptyFolders(emptySelected.map((f) => f.path));
      report(r, `Moved ${num(r.removed)} empty folder${r.removed === 1 ? "" : "s"} to the ${BIN}.`);
    } catch (e) {
      toast("error", String(e));
    } finally {
      setBusy(false);
    }
  };

  const loading = (
    <div className="card p-16 grid place-items-center text-muted">
      <Loader2 className="animate-spin mb-3" size={28} />
      Looking through the last scan…
    </div>
  );

  return (
    <div className="animate-rise pb-24">
      <PageHeader
        title="Projects & folders"
        subtitle="Build output of old coding projects, and folders with nothing in them."
        actions={
          <button className="btn-ghost" onClick={load} disabled={!dev || !empty}>
            <RefreshCw size={15} /> Check again
          </button>
        }
      />

      <BeforeAfter recycleNote={tab === "empty"} />

      <div className="flex gap-2 mb-4">
        {([
          ["build", "Build folders", dev?.length],
          ["empty", "Empty folders", empty?.length],
        ] as const).map(([id, label, count]) => (
          <button
            key={id}
            onClick={() => switchTab(id)}
            className={`h-9 px-4 rounded-lg border text-sm transition ${
              tab === id ? "bg-accent/10 border-accent text-accent font-medium" : "border-line text-muted hover:text-ink"
            }`}
          >
            {label}
            {count != null && <span className="ml-1.5 tabular-nums">· {num(count)}</span>}
          </button>
        ))}
      </div>

      {tab === "build" &&
        (!dev ? (
          loading
        ) : dev.length === 0 ? (
          <Empty icon={<Braces size={26} />} title="No build folders found">
            Declutter looks for node_modules, Rust target, Gradle build and .NET bin/obj folders next to their project files.
          </Empty>
        ) : (
          <>
            <div className="flex items-center gap-3 mb-3 text-sm">
              <label className="flex items-center gap-2 cursor-pointer select-none">
                <Checkbox checked={idleOnly} onChange={setIdleOnly} />
                Only projects not changed for {IDLE_DAYS}+ days
              </label>
              <span className="text-muted">
                {num(shownDev.length)} folders · {bytes(shownDev.reduce((a, f) => a + f.size, 0))}
              </span>
              <div className="flex-1" />
              {sel.size ? (
                <button className="btn-ghost" onClick={() => setSel(new Set())}>Clear</button>
              ) : (
                <button className="btn-ghost" onClick={() => setSel(new Set(shownDev.filter(isIdle).map((f) => f.path)))}>
                  Select idle projects
                </button>
              )}
            </div>
            {shownDev.length === 0 ? (
              <Empty icon={<Braces size={26} />} title="Every project was changed recently">
                Untick the filter above to see their build folders anyway.
              </Empty>
            ) : (
              <div className="card divide-y divide-line">
                {shownDev.map((f) => (
                  <label key={f.path} className="flex items-center gap-4 px-5 py-3.5 cursor-pointer hover:bg-panel/60 first:rounded-t-2xl last:rounded-b-2xl">
                    <Checkbox checked={sel.has(f.path)} onChange={(v) => toggle(f.path, v)} />
                    <div className="flex-1 min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="font-medium truncate">{f.projectName}</span>
                        <span className="chip bg-panel text-muted border border-line">{f.tool}</span>
                        <span className="text-xs text-muted">{f.path.split("\\").pop()}</span>
                      </div>
                      <div className="text-xs text-muted truncate mt-0.5" title={f.path}>{f.project}</div>
                    </div>
                    <div className="text-sm text-muted w-48 text-right whitespace-nowrap">
                      {f.lastActivity ? `changed ${ago(f.lastActivity)}` : "no source files"}
                    </div>
                    <button className="btn-ghost h-8 px-2" title={SHOW_IN} onClick={(e) => { e.preventDefault(); api.showInExplorer(f.path); }}>
                      <FolderOpen size={15} />
                    </button>
                    <div className="text-right w-24 shrink-0">
                      <div className="font-semibold tabular-nums">{bytes(f.size)}</div>
                      <div className="text-xs text-muted">{num(f.files)} files</div>
                    </div>
                  </label>
                ))}
              </div>
            )}
          </>
        ))}

      {tab === "empty" &&
        (!empty ? (
          loading
        ) : empty.length === 0 ? (
          <Empty icon={<FolderMinus size={26} />} title="No empty folders">
            Special folders such as Downloads or Pictures are never listed, even when empty.
          </Empty>
        ) : (
          <>
            <div className="flex items-center gap-3 mb-3 text-sm">
              <span className="text-muted">
                Folders with no files inside, not even in sub-folders. Folders at the top of a drive or your user folder are never listed.
              </span>
              <div className="flex-1" />
              <button className="btn-ghost shrink-0" onClick={() => setSel(sel.size ? new Set() : new Set(empty.map((f) => f.path)))}>
                {sel.size ? "Clear" : "Select all"}
              </button>
            </div>
            <div className="card divide-y divide-line">
              {empty.map((f) => (
                <label key={f.path} className="flex items-center gap-4 px-5 py-3 cursor-pointer hover:bg-panel/60 first:rounded-t-2xl last:rounded-b-2xl">
                  <Checkbox checked={sel.has(f.path)} onChange={(v) => toggle(f.path, v)} />
                  <div className="flex-1 min-w-0">
                    <div className="font-medium truncate">{f.name}</div>
                    <div className="text-xs text-muted truncate">{f.path}</div>
                  </div>
                  <div className="text-sm text-muted">{f.modified ? ago(f.modified) : ""}</div>
                </label>
              ))}
            </div>
          </>
        ))}

      {(tab === "build" ? devSelected : emptySelected).length > 0 && (
        <div className="fixed bottom-6 left-[250px] right-0 flex justify-center pointer-events-none z-40">
          <div className="card shadow-2xl px-5 py-3 flex items-center gap-5 pointer-events-auto animate-rise">
            <div>
              <div className="text-xs text-muted">{num(sel.size)} selected</div>
              <div className="font-semibold tabular-nums">
                {tab === "build" ? bytes(devSelected.reduce((a, f) => a + f.size, 0)) : "Empty folders"}
              </div>
            </div>
            <button className="btn-primary h-10 px-5" disabled={busy} onClick={tab === "build" ? removeDev : removeEmpty}>
              {busy ? <Loader2 size={16} className="animate-spin" /> : <Trash2 size={16} />}
              {tab === "build" ? "Delete build folders" : `Move to ${BIN}`}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
