import { useEffect, useMemo, useRef, useState } from "react";
import { Check, FolderOpen, Image as ImageIcon, Loader2, RefreshCw, ShieldCheck, Smartphone, Unplug, Video, Wifi } from "lucide-react";
import { api, FoundPhone, KnownPhone, on, PhoneInfo, PhoneMedia, PhoneProgress } from "../api";
import { Bar, Checkbox, Empty, PageHeader, useUI } from "../components/ui";
import { ago, bytes, num } from "../format";
import { isLinux } from "../platform";

type Kind = "video" | "photo";

export default function Phone() {
  const [phone, setPhone] = useState<PhoneInfo | null>(null);
  return phone ? <Connected phone={phone} setPhone={setPhone} /> : <Connect onConnected={setPhone} />;
}

/** Finding the phone and pairing with it. */
function Connect({ onConnected }: { onConnected: (p: PhoneInfo) => void }) {
  const { toast } = useUI();
  const [found, setFound] = useState<FoundPhone[] | null>(null);
  const [known, setKnown] = useState<KnownPhone[]>([]);
  const [addr, setAddr] = useState("");
  const [code, setCode] = useState("");
  const [check, setCheck] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const search = () => {
    setFound(null);
    api
      .phoneFind()
      .then((r) => {
        setFound(r.found);
        setKnown(r.known);
        if (!addr && r.found.length) setAddr(r.found[0].addr);
      })
      .catch((e) => toast("error", String(e)));
  };
  useEffect(search, []);
  useEffect(() => {
    const off = on<string>("phone-check", setCheck);
    return () => void off.then((f) => f());
  }, []);

  const isKnown = (a: string, name?: string) => known.some((k) => k.addr === a || (name && k.name === name));
  const needsCode = !isKnown(addr, found?.find((f) => f.addr === addr)?.name);

  const connect = async () => {
    setBusy(true);
    setError(null);
    setCheck(null);
    try {
      onConnected(await api.phoneConnect(addr.trim(), needsCode ? code : null));
    } catch (e) {
      setError(String(e));
    } finally {
      setBusy(false);
      setCheck(null);
    }
  };

  return (
    <div className="animate-rise pb-16 max-w-3xl">
      <PageHeader title="Phone" subtitle="See your Android phone's storage and move big videos and photos to this PC over Wi-Fi." />

      <div className="card p-5 mb-4">
        <div className="font-medium mb-2">On your phone</div>
        <ol className="text-sm text-muted leading-relaxed list-decimal pl-5">
          <li>Open Declutter and tap <b className="text-ink">Connect to PC</b> on Home.</li>
          <li>Keep that screen open, on the same Wi-Fi as this PC.</li>
        </ol>
      </div>

      <div className="card p-5">
        <div className="flex items-center gap-2 font-medium">
          <Wifi size={16} className="text-accent" /> Phones on this network
          <div className="flex-1" />
          <button className="btn-ghost h-8" onClick={search} disabled={found === null || busy}>
            <RefreshCw size={14} /> Look again
          </button>
        </div>
        <div className="mt-3 grid gap-2">
          {found === null ? (
            <div className="text-sm text-muted flex items-center gap-2"><Loader2 size={14} className="animate-spin" /> Looking…</div>
          ) : found.length === 0 ? (
            <div className="text-sm text-muted">None found. Type the address shown on the phone below; some routers don't let devices find each other.</div>
          ) : (
            found.map((f) => (
              <button
                key={f.addr}
                onClick={() => setAddr(f.addr)}
                className={`flex items-center gap-3 p-3 rounded-lg border text-left transition ${addr === f.addr ? "border-accent bg-accent/5" : "border-line hover:bg-panel/60"}`}
              >
                <Smartphone size={18} className="text-accent" />
                <span className="font-medium">{f.name}</span>
                <span className="text-xs text-muted">{f.addr}</span>
                {isKnown(f.addr, f.name) && <span className="chip bg-good/10 text-good">paired</span>}
              </button>
            ))
          )}
        </div>

        <div className="grid sm:grid-cols-2 gap-4 mt-5">
          <label className="text-sm">
            <div className="font-medium mb-1">Address</div>
            <input className="input w-full" placeholder="192.168.1.23:47231" value={addr} onChange={(e) => setAddr(e.target.value)} />
          </label>
          {needsCode && (
            <label className="text-sm">
              <div className="font-medium mb-1">Pairing code</div>
              <input
                className="input w-full font-mono uppercase tracking-wider"
                placeholder="K7QF2-MXD9P"
                value={code}
                onChange={(e) => setCode(e.target.value)}
              />
            </label>
          )}
        </div>
        {needsCode && (
          <p className="text-xs text-muted mt-2">
            Shown on the phone. Declutter uses it once to make sure it's talking to your phone and not something pretending to be it.
          </p>
        )}

        <div className="mt-5 flex items-center gap-3">
          <button className="btn-primary" disabled={busy || !addr.trim() || (needsCode && code.replace(/[^a-z0-9]/gi, "").length !== 10)} onClick={connect}>
            {busy ? <Loader2 size={16} className="animate-spin" /> : <Smartphone size={16} />} Connect
          </button>
          {error && <span className="text-sm text-warn">{error}</span>}
        </div>

        {busy && check && (
          <div className="mt-5 p-4 rounded-xl bg-accent/10 flex items-center gap-4">
            <div className="text-4xl font-bold font-mono tracking-widest text-accent">{check}</div>
            <div className="text-sm">
              <div className="font-medium">Tap Allow on the phone if it shows this number.</div>
              <div className="text-muted">If the number is different, tap Don't allow: something else is trying to connect.</div>
            </div>
          </div>
        )}
      </div>

      <p className="text-xs text-muted mt-4 px-1 flex items-center gap-1.5">
        <ShieldCheck size={13} /> The connection is encrypted and stays on your network. Nothing goes through the internet.
      </p>
    </div>
  );
}

/** A connected phone: its storage and biggest media. */
function Connected({ phone, setPhone }: { phone: PhoneInfo; setPhone: (p: PhoneInfo | null) => void }) {
  const { confirm, toast } = useUI();
  const [media, setMedia] = useState<PhoneMedia[] | null>(null);
  const [kind, setKind] = useState<Kind>("video");
  const [sel, setSel] = useState<Set<string>>(new Set());
  const [progress, setProgress] = useState<PhoneProgress | null>(null);
  const [lastFolder, setLastFolder] = useState<string | null>(null);

  const load = () => {
    setMedia(null);
    setSel(new Set());
    api.phoneMedia().then(setMedia).catch(lost);
  };
  const lost = (e: unknown) => {
    toast("error", `${e}`);
    if (/Not connected|Couldn't reach|Not allowed/.test(String(e))) setPhone(null);
  };
  useEffect(load, []);
  useEffect(() => {
    const off = on<PhoneProgress>("phone-progress", setProgress);
    return () => void off.then((f) => f());
  }, []);

  const shown = useMemo(() => (media ?? []).filter((m) => m.kind === kind), [media, kind]);
  const selected = (media ?? []).filter((m) => sel.has(m.id));
  const selectedSize = selected.reduce((a, m) => a + m.size, 0);
  const used = phone.storage.total - phone.storage.free;

  const toggle = (id: string, v: boolean) => {
    const s = new Set(sel);
    v ? s.add(id) : s.delete(id);
    setSel(s);
  };

  const move = async (remove: boolean) => {
    if (remove) {
      const ok = await confirm({
        title: `Move ${num(selected.length)} file${selected.length === 1 ? "" : "s"} (${bytes(selectedSize)}) to this PC?`,
        body: (
          <>
            Each file is copied to <b className="text-ink">{isLinux ? "Pictures/From phone" : "Pictures\\From phone"}</b> and checked. Only a file whose copy matches exactly is then moved to
            Declutter's trash on the phone, where you can restore it for 30 days. Empty that trash on the phone to free the space.
          </>
        ),
        confirm: "Move to this PC",
      });
      if (!ok) return;
    }
    setProgress({ done: 0, total: selected.length, bytes: 0, totalBytes: selectedSize, current: "" });
    try {
      const r = await api.phoneMove(selected, remove);
      setLastFolder(r.folder);
      const what = remove
        ? `Moved ${num(r.removed)} file${r.removed === 1 ? "" : "s"} (${bytes(r.copiedBytes)}) to this PC. To free ${bytes(r.freedOnPhone)} on the phone, empty Declutter's trash there.`
        : `Copied ${num(r.copied)} file${r.copied === 1 ? "" : "s"} (${bytes(r.copiedBytes)}) to this PC.`;
      toast(r.errors.length ? "info" : "ok", r.errors.length ? `${what} ${r.errors.length} had problems: ${r.errors.slice(0, 2).join("; ")}` : what);
      if (remove) {
        api.phoneStorage().then((storage) => setPhone({ ...phone, storage })).catch(() => {});
        load();
      } else {
        setSel(new Set());
      }
    } catch (e) {
      lost(e);
    } finally {
      setProgress(null);
    }
  };

  const disconnect = () => {
    api.phoneDisconnect();
    setPhone(null);
  };

  return (
    <div className="animate-rise pb-24">
      <PageHeader
        title={phone.name}
        subtitle="Connected over Wi-Fi."
        actions={
          <>
            {lastFolder && (
              <button className="btn-ghost" onClick={() => api.showInExplorer(lastFolder)}>
                <FolderOpen size={15} /> Open folder
              </button>
            )}
            <button className="btn-ghost" onClick={load} disabled={!media}>
              <RefreshCw size={15} /> Refresh
            </button>
            <button className="btn-ghost" onClick={disconnect}>
              <Unplug size={15} /> Disconnect
            </button>
          </>
        }
      />

      <div className="card p-5 mb-5">
        <div className="flex items-baseline justify-between mb-2">
          <div className="font-medium">Phone storage</div>
          <div className="text-sm text-muted">
            {bytes(phone.storage.free)} free of {bytes(phone.storage.total)}
          </div>
        </div>
        <Bar value={phone.storage.total ? used / phone.storage.total : 0} />
      </div>

      <div className="flex items-center gap-2 mb-4">
        {([
          ["video", "Videos", Video],
          ["photo", "Photos", ImageIcon],
        ] as const).map(([k, label, Icon]) => {
          const list = (media ?? []).filter((m) => m.kind === k);
          return (
            <button
              key={k}
              onClick={() => setKind(k)}
              className={`h-9 px-4 rounded-lg border text-sm transition flex items-center gap-2 ${
                kind === k ? "bg-accent/10 border-accent text-accent font-medium" : "border-line text-muted hover:text-ink"
              }`}
            >
              <Icon size={15} /> {label}
              {media && <span className="tabular-nums">· {num(list.length)} · {bytes(list.reduce((a, m) => a + m.size, 0))}</span>}
            </button>
          );
        })}
        <div className="flex-1" />
        {shown.length > 0 && (
          <button className="btn-ghost" onClick={() => setSel(sel.size ? new Set() : new Set(shown.map((m) => m.id)))}>
            {sel.size ? "Clear" : "Select all"}
          </button>
        )}
      </div>

      {!media ? (
        <div className="card p-16 grid place-items-center text-muted">
          <Loader2 className="animate-spin mb-3" size={28} />
          Asking the phone for its biggest files…
        </div>
      ) : shown.length === 0 ? (
        <Empty icon={kind === "video" ? <Video size={26} /> : <ImageIcon size={26} />} title={`No ${kind === "video" ? "videos" : "photos"} of 1 MB or more`} />
      ) : (
        <div className="card divide-y divide-line">
          {shown.map((m) => (
            <label key={m.id} className="flex items-center gap-4 px-5 py-2.5 cursor-pointer hover:bg-panel/60 first:rounded-t-2xl last:rounded-b-2xl">
              <Checkbox checked={sel.has(m.id)} onChange={(v) => toggle(m.id, v)} />
              <Thumb id={m.id} kind={m.kind} />
              <div className="flex-1 min-w-0">
                <div className="font-medium truncate">{m.name}</div>
                <div className="text-xs text-muted truncate" title={m.folder}>{m.folder.replace(/^\/storage\/emulated\/0\/?/, "")}</div>
              </div>
              <div className="text-sm text-muted w-36 text-right whitespace-nowrap">{ago(m.modified)}</div>
              <div className="font-semibold tabular-nums w-20 text-right shrink-0">{bytes(m.size)}</div>
            </label>
          ))}
        </div>
      )}

      {progress ? (
        <div className="fixed bottom-6 left-[250px] right-0 flex justify-center pointer-events-none z-40">
          <div className="card shadow-2xl px-5 py-3 w-[460px] pointer-events-auto animate-rise">
            <div className="flex items-center justify-between text-sm mb-2">
              <span className="truncate">
                {progress.done < progress.total ? `${num(progress.done + 1)} of ${num(progress.total)}: ${progress.current}` : "Finishing…"}
              </span>
              <button className="btn-ghost h-7 px-2 text-xs" onClick={() => api.phoneCancel()}>Stop</button>
            </div>
            <Bar value={progress.totalBytes ? progress.bytes / progress.totalBytes : 0} />
            <div className="text-xs text-muted mt-1">
              {bytes(progress.bytes)} of {bytes(progress.totalBytes)}
            </div>
          </div>
        </div>
      ) : (
        selected.length > 0 && (
          <div className="fixed bottom-6 left-[250px] right-0 flex justify-center pointer-events-none z-40">
            <div className="card shadow-2xl px-5 py-3 flex items-center gap-4 pointer-events-auto animate-rise">
              <div>
                <div className="text-xs text-muted">{num(selected.length)} selected</div>
                <div className="font-semibold tabular-nums">{bytes(selectedSize)}</div>
              </div>
              <button className="btn-ghost h-10 px-4" onClick={() => move(false)}>Copy only</button>
              <button className="btn-primary h-10 px-5" onClick={() => move(true)}>
                <Check size={16} /> Move to this PC
              </button>
            </div>
          </div>
        )
      )}
    </div>
  );
}

const thumbs = new Map<string, string>();

/** A preview fetched from the phone the first time the row is on screen. */
function Thumb({ id, kind }: { id: string; kind: Kind }) {
  const [src, setSrc] = useState(thumbs.get(id) ?? null);
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (src || !ref.current) return;
    const io = new IntersectionObserver(([e]) => {
      if (!e.isIntersecting) return;
      io.disconnect();
      api
        .phoneThumb(id)
        .then((url) => {
          thumbs.set(id, url);
          setSrc(url);
        })
        .catch(() => {});
    });
    io.observe(ref.current);
    return () => io.disconnect();
  }, [id, src]);
  return (
    <div ref={ref} className="w-12 h-12 rounded-lg bg-panel border border-line overflow-hidden grid place-items-center shrink-0">
      {src ? <img src={src} alt="" className="w-full h-full object-cover" /> : kind === "video" ? <Video size={18} className="text-muted" /> : <ImageIcon size={18} className="text-muted" />}
    </div>
  );
}
