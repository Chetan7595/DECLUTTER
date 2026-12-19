import { useEffect, useMemo, useState } from "react";
import { Cloud as CloudIcon, CloudOff, FolderOpen, HardDrive, Loader2, Pin, RefreshCw } from "lucide-react";
import { api, CloudOverview } from "../api";
import { useStore } from "../store";
import { Checkbox, Empty, PageHeader, useUI } from "../components/ui";
import { ago, bytes, num } from "../format";

const IDLE_DAYS = 90;
const DAY = 86_400;

export default function Cloud() {
  const { changed } = useStore();
  const { confirm, toast } = useUI();
  const [data, setData] = useState<CloudOverview | null>(null);
  const [sel, setSel] = useState<Set<string>>(new Set());
  const [idleOnly, setIdleOnly] = useState(false);
  const [busy, setBusy] = useState(false);

  const load = () => {
    setData(null);
    setSel(new Set());
    api.cloudOverview().then(setData).catch((e) => toast("error", String(e)));
  };
  useEffect(load, []);

  const now = Date.now() / 1000;
  const isIdle = (lastUsed: number) => now - lastUsed >= IDLE_DAYS * DAY;
  const shown = useMemo(() => (data?.files ?? []).filter((f) => !idleOnly || isIdle(f.lastUsed)), [data, idleOnly]);
  const selected = (data?.files ?? []).filter((f) => sel.has(f.path));
  const selectedSize = selected.reduce((a, f) => a + f.size, 0);

  const toggle = (path: string, v: boolean) => {
    const s = new Set(sel);
    v ? s.add(path) : s.delete(path);
    setSel(s);
  };

  const free = async () => {
    const pinned = selected.filter((f) => f.pinned).length;
    const ok = await confirm({
      title: `Free up ${bytes(selectedSize)} on this PC?`,
      body: (
        <>
          {num(selected.length)} file{selected.length === 1 ? "" : "s"} will be kept in OneDrive only. Nothing is deleted: they stay in your OneDrive
          and on your other devices, and open as usual when you're online (OneDrive downloads them again).
          {pinned > 0 && (
            <p className="mt-2">
              {num(pinned)} of them {pinned === 1 ? "is" : "are"} set to "Always keep on this device"; that setting is turned off for{" "}
              {pinned === 1 ? "it" : "them"}.
            </p>
          )}
        </>
      ),
      confirm: "Free up space",
    });
    if (!ok) return;
    setBusy(true);
    try {
      const r = await api.makeOnlineOnly(selected.map((f) => f.path));
      toast(
        r.failed ? "info" : "ok",
        `${num(r.removed)} file${r.removed === 1 ? "" : "s"} (${bytes(r.freed)}) are now online-only. OneDrive frees the space within a few seconds.` +
          (r.failed ? ` ${num(r.failed)} couldn't be changed (open in an app, already online-only, or OneDrive isn't running).` : ""),
      );
      changed();
      load();
    } catch (e) {
      toast("error", String(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="animate-rise pb-24">
      <PageHeader
        title="OneDrive"
        subtitle="Get space back from synced files without deleting them."
        actions={
          <button className="btn-ghost" onClick={load} disabled={!data}>
            <RefreshCw size={15} /> Check again
          </button>
        }
      />

      {!data ? (
        <div className="card p-16 grid place-items-center text-muted">
          <Loader2 className="animate-spin mb-3" size={28} />
          Reading your OneDrive folder… nothing is downloaded.
        </div>
      ) : data.roots.length === 0 ? (
        <Empty icon={<CloudOff size={26} />} title="OneDrive isn't set up on this PC">
          When OneDrive syncs a folder here, Declutter shows how much of it is stored on this PC and lets you keep big files in the cloud only.
        </Empty>
      ) : (
        <>
          <div className="grid gap-4 md:grid-cols-2 mb-6">
            {data.roots.map((r) => (
              <div key={r.path} className="card p-5">
                <div className="flex items-center gap-2 font-medium">
                  <CloudIcon size={16} className="text-accent" /> {r.name}
                  <span className="text-xs text-muted truncate" title={r.path}>{r.path}</span>
                </div>
                <div className="mt-4 grid grid-cols-2 gap-4">
                  <div>
                    <div className="flex items-center gap-1.5 text-xs text-muted"><HardDrive size={13} /> On this PC</div>
                    <div className="text-xl font-semibold tabular-nums mt-0.5">{bytes(r.localSize)}</div>
                    <div className="text-xs text-muted">{num(r.localFiles)} files{r.pinnedSize ? ` · ${bytes(r.pinnedSize)} always kept` : ""}</div>
                  </div>
                  <div>
                    <div className="flex items-center gap-1.5 text-xs text-muted"><CloudIcon size={13} /> Online-only</div>
                    <div className="text-xl font-semibold tabular-nums mt-0.5">{bytes(r.onlineSize)}</div>
                    <div className="text-xs text-muted">{num(r.onlineFiles)} files, using no space here</div>
                  </div>
                </div>
              </div>
            ))}
          </div>

          <div className="card p-4 mb-4 text-sm text-muted leading-relaxed">
            <span className="font-medium text-ink">Online-only is safer than deleting.</span> Deleting a file in OneDrive also deletes it from the
            cloud and your other devices. Online-only keeps it everywhere and only removes the copy on this PC; it downloads again when you open it.
          </div>

          {data.files.length === 0 ? (
            <Empty icon={<CloudIcon size={26} />} title="No big files stored on this PC">
              Every file of 1 MB or more in OneDrive is already online-only.
            </Empty>
          ) : (
            <>
              <div className="flex items-center gap-3 mb-3 text-sm">
                <label className="flex items-center gap-2 cursor-pointer select-none">
                  <Checkbox checked={idleOnly} onChange={setIdleOnly} />
                  Only files not used for {IDLE_DAYS}+ days
                </label>
                <span className="text-muted">
                  Biggest {num(shown.length)} files stored on this PC · {bytes(shown.reduce((a, f) => a + f.size, 0))}
                </span>
                <div className="flex-1" />
                {sel.size ? (
                  <button className="btn-ghost" onClick={() => setSel(new Set())}>Clear</button>
                ) : (
                  <button
                    className="btn-ghost"
                    onClick={() => setSel(new Set(shown.filter((f) => !f.pinned && isIdle(f.lastUsed)).map((f) => f.path)))}
                  >
                    Select unused files
                  </button>
                )}
              </div>
              <div className="card divide-y divide-line">
                {shown.map((f) => (
                  <label key={f.path} className="flex items-center gap-4 px-5 py-3 cursor-pointer hover:bg-panel/60 first:rounded-t-2xl last:rounded-b-2xl">
                    <Checkbox checked={sel.has(f.path)} onChange={(v) => toggle(f.path, v)} />
                    <div className="flex-1 min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="font-medium truncate">{f.name}</span>
                        {f.pinned && (
                          <span className="chip bg-panel text-muted border border-line" title="Set to 'Always keep on this device'">
                            <Pin size={11} /> always kept
                          </span>
                        )}
                      </div>
                      <div className="text-xs text-muted truncate" title={f.folder}>{f.folder}</div>
                    </div>
                    <div className="text-sm text-muted w-36 text-right whitespace-nowrap">{f.lastUsed ? `used ${ago(f.lastUsed)}` : ""}</div>
                    <button className="btn-ghost h-8 px-2" title="Show in Explorer" onClick={(e) => { e.preventDefault(); api.showInExplorer(f.path); }}>
                      <FolderOpen size={15} />
                    </button>
                    <div className="font-semibold tabular-nums w-20 text-right shrink-0">{bytes(f.size)}</div>
                  </label>
                ))}
              </div>
            </>
          )}
        </>
      )}

      {selected.length > 0 && (
        <div className="fixed bottom-6 left-[250px] right-0 flex justify-center pointer-events-none z-40">
          <div className="card shadow-2xl px-5 py-3 flex items-center gap-5 pointer-events-auto animate-rise">
            <div>
              <div className="text-xs text-muted">{num(selected.length)} selected</div>
              <div className="font-semibold tabular-nums">{bytes(selectedSize)}</div>
            </div>
            <button className="btn-primary h-10 px-5" disabled={busy} onClick={free}>
              {busy ? <Loader2 size={16} className="animate-spin" /> : <CloudIcon size={16} />}
              Keep in OneDrive only
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
