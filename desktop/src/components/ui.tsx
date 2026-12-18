import { ReactNode, createContext, useCallback, useContext, useEffect, useState } from "react";
import { AlertTriangle, CheckCircle2, Info, X } from "lucide-react";

export function PageHeader({ title, subtitle, actions }: { title: string; subtitle?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="flex items-end justify-between gap-6 mb-6">
      <div>
        <h1 className="text-[26px] font-semibold tracking-tight">{title}</h1>
        {subtitle && <p className="text-muted mt-1">{subtitle}</p>}
      </div>
      {actions && <div className="flex gap-2 shrink-0">{actions}</div>}
    </div>
  );
}

export function Bar({ value, color, className = "" }: { value: number; color?: string; className?: string }) {
  return (
    <div className={`h-2 rounded-full bg-line/70 overflow-hidden ${className}`}>
      <div
        className="h-full rounded-full transition-[width] duration-700 ease-out"
        style={{ width: `${Math.max(0, Math.min(100, value * 100))}%`, background: color ?? "rgb(var(--accent))" }}
      />
    </div>
  );
}

export function Empty({ icon, title, children }: { icon: ReactNode; title: string; children?: ReactNode }) {
  return (
    <div className="card p-12 flex flex-col items-center text-center animate-rise">
      <div className="w-14 h-14 rounded-2xl bg-accent/10 text-accent grid place-items-center mb-4">{icon}</div>
      <h3 className="text-lg font-semibold">{title}</h3>
      <div className="text-muted mt-1 max-w-md">{children}</div>
    </div>
  );
}

export function Checkbox({ checked, onChange, disabled }: { checked: boolean; onChange: (v: boolean) => void; disabled?: boolean }) {
  return (
    <button
      type="button"
      role="checkbox"
      aria-checked={checked}
      disabled={disabled}
      onClick={(e) => {
        e.stopPropagation();
        onChange(!checked);
      }}
      className={`w-[18px] h-[18px] rounded-[5px] border grid place-items-center transition shrink-0 disabled:opacity-40 ${
        checked ? "bg-accent border-accent" : "border-muted/50 bg-card hover:border-accent"
      }`}
    >
      {checked && (
        <svg viewBox="0 0 12 12" className="w-3 h-3 text-white dark:text-black">
          <path d="M2.5 6.2l2.3 2.3 4.7-5" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
        </svg>
      )}
    </button>
  );
}

// ---------- confirm dialog ----------

interface ConfirmOpts {
  title: string;
  body: ReactNode;
  confirm: string;
  danger?: boolean;
}
type ConfirmFn = (o: ConfirmOpts) => Promise<boolean>;
type ToastFn = (kind: "ok" | "info" | "error", text: string) => void;
const Ctx = createContext<{ confirm: ConfirmFn; toast: ToastFn }>(null!);
export const useUI = () => useContext(Ctx);

export function UIProvider({ children }: { children: ReactNode }) {
  const [dlg, setDlg] = useState<(ConfirmOpts & { resolve: (v: boolean) => void }) | null>(null);
  const [toasts, setToasts] = useState<{ id: number; kind: "ok" | "info" | "error"; text: string }[]>([]);

  const confirm = useCallback<ConfirmFn>((o) => new Promise((resolve) => setDlg({ ...o, resolve })), []);
  const toast = useCallback<ToastFn>((kind, text) => {
    const id = Date.now() + Math.random();
    setToasts((t) => [...t, { id, kind, text }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 6000);
  }, []);

  const close = (v: boolean) => {
    dlg?.resolve(v);
    setDlg(null);
  };

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && dlg && close(false);
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  return (
    <Ctx.Provider value={{ confirm, toast }}>
      {children}
      {dlg && (
        <div className="fixed inset-0 z-50 bg-black/40 backdrop-blur-[2px] grid place-items-center p-6" onClick={() => close(false)}>
          <div className="card w-full max-w-md p-6 shadow-2xl animate-rise" onClick={(e) => e.stopPropagation()}>
            <div className="flex gap-3">
              <div className={`w-10 h-10 rounded-xl grid place-items-center shrink-0 ${dlg.danger ? "bg-bad/10 text-bad" : "bg-accent/10 text-accent"}`}>
                {dlg.danger ? <AlertTriangle size={20} /> : <Info size={20} />}
              </div>
              <div>
                <h3 className="text-lg font-semibold">{dlg.title}</h3>
                <div className="text-muted mt-1.5 leading-relaxed">{dlg.body}</div>
              </div>
            </div>
            <div className="flex justify-end gap-2 mt-6">
              <button className="btn-ghost" onClick={() => close(false)}>Cancel</button>
              <button className={dlg.danger ? "btn-danger" : "btn-primary"} onClick={() => close(true)} autoFocus>
                {dlg.confirm}
              </button>
            </div>
          </div>
        </div>
      )}
      <div className="fixed bottom-5 right-5 z-50 flex flex-col gap-2 w-[360px]">
        {toasts.map((t) => (
          <div key={t.id} className="card p-4 flex gap-3 items-start shadow-xl animate-rise">
            {t.kind === "ok" ? (
              <CheckCircle2 className="text-good shrink-0" size={20} />
            ) : t.kind === "error" ? (
              <AlertTriangle className="text-bad shrink-0" size={20} />
            ) : (
              <Info className="text-accent shrink-0" size={20} />
            )}
            <div className="flex-1 text-sm leading-relaxed">{t.text}</div>
            <button className="text-muted hover:text-ink" onClick={() => setToasts((x) => x.filter((y) => y.id !== t.id))}>
              <X size={16} />
            </button>
          </div>
        ))}
      </div>
    </Ctx.Provider>
  );
}
