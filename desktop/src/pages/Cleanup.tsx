import { useEffect, useState } from "react";
import { Loader2, RefreshCw, ShieldCheck, Sparkles, Trash2, Undo2 } from "lucide-react";
import { api, JunkCategory } from "../api";
import { useStore } from "../store";
import { Checkbox, PageHeader, useUI } from "../components/ui";
import { bytes, num } from "../format";
import BeforeAfter from "../components/BeforeAfter";
import { BIN, SYSTEM } from "../platform";

export default function Cleanup() {
  const { changed, version } = useStore();
  const { confirm, toast } = useUI();
  const [cats, setCats] = useState<JunkCategory[] | null>(null);
  const [sel, setSel] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);
  const [bin, setBin] = useState<{ size: number; items: number } | null>(null);

  const load = () => {
    setCats(null);
    api.junk().then((c) => {
      setCats(c);
      setSel(new Set(c.filter((x) => x.recommended && x.size > 0).map((x) => x.id)));
    });
    api.recycleBin().then(setBin);
  };
  useEffect(load, [version]);

  const chosen = cats?.filter((c) => sel.has(c.id)) ?? [];
  const total = chosen.reduce((a, c) => a + c.size, 0);

  const clean = async () => {
    const direct = chosen.filter((c) => !c.recycle);
    const ok = await confirm({
      title: `Clean ${bytes(total)}?`,
      body: (
        <>
          {num(chosen.reduce((a, c) => a + c.files, 0))} files in: {chosen.map((c) => c.name).join(", ")}.
          {direct.length > 0 && <p className="mt-2">Temporary files and caches are removed directly. Apps rebuild them when needed.</p>}
          {chosen.some((c) => c.recycle) && <p className="mt-2">Old installers go to the {BIN}.</p>}
        </>
      ),
      confirm: "Clean now",
    });
    if (!ok) return;
    setBusy(true);
    try {
      const r = await api.cleanJunk(chosen.map((c) => c.id));
      toast("ok", `Freed ${bytes(r.freed)} (${num(r.removed)} files).${r.failed ? ` ${num(r.failed)} files were in use and were skipped.` : ""}`);
      changed();
    } catch (e) {
      toast("error", String(e));
    } finally {
      setBusy(false);
    }
  };

  const emptyBin = async () => {
    if (!bin) return;
    const ok = await confirm({
      title: `Empty the ${BIN}?`,
      body: `${num(bin.items)} items (${bytes(bin.size)}) will be deleted permanently. This can't be undone.`,
      confirm: "Empty permanently",
      danger: true,
    });
    if (!ok) return;
    try {
      await api.emptyRecycleBin();
      toast("ok", `${BIN} emptied: ${bytes(bin.size)} freed.`);
      changed();
    } catch (e) {
      toast("error", String(e));
    }
  };

  return (
    <div className="animate-rise pb-24">
      <PageHeader
        title="Junk cleanup"
        subtitle={`Files ${SYSTEM} and your apps leave behind. Safe to remove.`}
        actions={
          <button className="btn-ghost" onClick={load} disabled={!cats}>
            <RefreshCw size={15} /> Check again
          </button>
        }
      />

      <BeforeAfter />

      {!cats ? (
        <div className="card p-16 grid place-items-center text-muted">
          <Loader2 className="animate-spin mb-3" size={28} />
          Looking for junk files…
        </div>
      ) : (
        <div className="card divide-y divide-line">
          {cats.map((c) => (
            <label key={c.id} className="flex items-start gap-4 px-5 py-4 cursor-pointer hover:bg-panel/60 first:rounded-t-2xl last:rounded-b-2xl">
              <div className="pt-0.5">
                <Checkbox
                  checked={sel.has(c.id)}
                  disabled={c.size === 0}
                  onChange={(v) => {
                    const s = new Set(sel);
                    v ? s.add(c.id) : s.delete(c.id);
                    setSel(s);
                  }}
                />
              </div>
              <div className="flex-1 min-w-0">
                <div className="flex items-center gap-2 flex-wrap">
                  <span className="font-medium">{c.name}</span>
                  {c.recycle ? (
                    <span className="chip bg-good/10 text-good"><Undo2 size={11} /> {BIN}</span>
                  ) : (
                    <span className="chip bg-panel text-muted border border-line">Removed directly</span>
                  )}
                  {c.needsAdmin && <span className="chip bg-warn/10 text-warn"><ShieldCheck size={11} /> Needs admin</span>}
                </div>
                <div className="text-sm text-muted mt-1 leading-relaxed">{c.description}</div>
              </div>
              <div className="text-right shrink-0 w-28">
                <div className="font-semibold tabular-nums">{bytes(c.size)}</div>
                <div className="text-xs text-muted">{num(c.files)} files</div>
              </div>
            </label>
          ))}
        </div>
      )}

      {bin && (
        <div className="card p-5 mt-6 flex items-center gap-4">
          <div className="w-11 h-11 rounded-xl bg-panel border border-line grid place-items-center">
            <Trash2 size={20} className="text-muted" />
          </div>
          <div className="flex-1">
            <div className="font-medium">{BIN}</div>
            <div className="text-sm text-muted">
              {bin.items ? `${num(bin.items)} items · ${bytes(bin.size)}. Files you delete here stay until you empty it.` : "Empty"}
            </div>
          </div>
          <button className="btn-ghost" onClick={() => api.openRecycleBin()}>Open</button>
          <button className="btn-ghost text-bad" disabled={!bin.items} onClick={emptyBin}>Empty…</button>
        </div>
      )}

      {cats && (
        <div className="fixed bottom-6 left-[250px] right-0 flex justify-center pointer-events-none">
          <div className="card shadow-2xl px-5 py-3 flex items-center gap-5 pointer-events-auto animate-rise">
            <div>
              <div className="text-xs text-muted">Selected</div>
              <div className="font-semibold tabular-nums">{bytes(total)}</div>
            </div>
            <button className="btn-primary h-10 px-5" disabled={!chosen.length || busy} onClick={clean}>
              {busy ? <Loader2 className="animate-spin" size={16} /> : <Sparkles size={16} />}
              {busy ? "Cleaning…" : "Clean selected"}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
