import { useEffect, useState } from "react";
import { BellRing, CalendarClock, Download, HardDrive, Loader2, RefreshCw } from "lucide-react";
import { AlertsView, api } from "../api";
import { Checkbox, PageHeader, useUI } from "../components/ui";
import { bytes } from "../format";
import { APP_VERSION, UpdateState } from "../update";
import { SYSTEM, isLinux } from "../platform";

const THRESHOLDS = [5, 10, 15, 20];

export default function Settings({ updates }: { updates: UpdateState }) {
  const { toast } = useUI();
  const [view, setView] = useState<AlertsView | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    api.alerts().then(setView).catch((e) => toast("error", String(e)));
  }, []);

  const save = async (lowStorage: boolean, thresholdPercent: number) => {
    setSaving(true);
    try {
      const v = await api.setAlerts(lowStorage, thresholdPercent);
      setView(v);
      if (lowStorage && !view?.settings.lowStorage) toast("ok", "Declutter will check your drives once a day.");
    } catch (e) {
      toast("error", `Couldn't update the daily check: ${e}`);
    } finally {
      setSaving(false);
    }
  };

  const test = async () => {
    try {
      await api.testNotification();
      toast(
        "info",
        isLinux
          ? "Sent. If nothing appeared, check that notifications are on in your system settings."
          : "Sent. If nothing appeared, check that notifications are on for Declutter in Windows Settings.",
      );
    } catch (e) {
      toast("error", String(e));
    }
  };

  if (!view) {
    return (
      <div className="card p-16 grid place-items-center text-muted">
        <Loader2 className="animate-spin" size={28} />
      </div>
    );
  }

  const s = view.settings;
  const fixed = view.drives.filter((d) => !d.removable && d.total > 0);

  return (
    <div className="animate-rise pb-16 max-w-3xl">
      <PageHeader title="Settings" subtitle="Alerts that work even when Declutter is closed, and updates." />

      <div className="card p-5">
        <label className="flex items-start gap-4 cursor-pointer">
          <div className="pt-1">
            <Checkbox checked={s.lowStorage} disabled={saving} onChange={(v) => save(v, s.thresholdPercent)} />
          </div>
          <div className="flex-1">
            <div className="flex items-center gap-2 font-medium">
              <BellRing size={16} className="text-accent" /> Low storage alert
              {saving && <Loader2 size={14} className="animate-spin text-muted" />}
            </div>
            <div className="text-sm text-muted mt-1 leading-relaxed">
              Once a day, {SYSTEM} runs a quick check (no scan) and shows a notification when a drive is almost full. If the PC is off at
              noon, the check runs soon after you turn it on. USB sticks and SD cards are ignored.
            </div>
          </div>
        </label>

        {s.lowStorage && (
          <div className="mt-5 pl-[34px]">
            <div className="text-sm font-medium mb-2">Alert when free space is below</div>
            <div className="flex gap-2">
              {THRESHOLDS.map((p) => (
                <button
                  key={p}
                  disabled={saving}
                  onClick={() => save(true, p)}
                  className={`h-9 w-16 rounded-lg border text-sm transition ${
                    s.thresholdPercent === p ? "bg-accent/10 border-accent text-accent font-medium" : "border-line text-muted hover:text-ink"
                  }`}
                >
                  {p}%
                </button>
              ))}
            </div>

            <div className="mt-5 grid gap-2">
              {fixed.map((d) => {
                const pct = Math.round((d.free / d.total) * 100);
                const low = d.free * 100 < d.total * s.thresholdPercent;
                return (
                  <div key={d.mount} className="flex items-center gap-3 text-sm">
                    <HardDrive size={15} className="text-muted" />
                    <span className="w-10 font-medium">{d.mount.replace(/\\$/, "")}</span>
                    <span className="text-muted">
                      {bytes(d.free)} free of {bytes(d.total)} ({pct}%)
                    </span>
                    {low && <span className="chip bg-warn/10 text-warn">below {s.thresholdPercent}%</span>}
                  </div>
                );
              })}
            </div>

            <div className="mt-5 flex items-center gap-3 text-sm">
              <CalendarClock size={15} className={view.taskScheduled ? "text-good" : "text-warn"} />
              <span className="text-muted">
                {view.taskScheduled
                  ? isLinux
                    ? "Daily check is set up as a systemd timer (\"declutter-storage-check\")."
                    : "Daily check is set up in Windows Task Scheduler (\"Declutter storage check\")."
                  : "The daily check isn't set up. Turn the alert off and on again to retry."}
              </span>
            </div>
            <button className="btn-ghost mt-4" onClick={test}>
              Send a test notification
            </button>
          </div>
        )}
      </div>

      <p className="text-xs text-muted mt-4 px-1">
        {isLinux
          ? "Turning the alert off removes the timer. Turn it off before uninstalling Declutter."
          : "Turning the alert off removes the scheduled task. Uninstalling Declutter removes it too."}
      </p>

      <Updates u={updates} />
    </div>
  );
}

function Updates({ u }: { u: UpdateState }) {
  return (
    <div className="card p-5 mt-6">
      <label className="flex items-start gap-4 cursor-pointer">
        <div className="pt-1">
          <Checkbox checked={u.enabled} onChange={u.setEnabled} />
        </div>
        <div className="flex-1">
          <div className="flex items-center gap-2 font-medium">
            <Download size={16} className="text-accent" /> Check for new versions
          </div>
          <div className="text-sm text-muted mt-1 leading-relaxed">
            Once a day Declutter asks GitHub whether a newer version is out and tells you in the sidebar. Nothing about your PC or
            your files is sent. Updates are never installed by themselves.
          </div>
        </div>
      </label>

      <div className="mt-4 pl-[34px] flex flex-wrap items-center gap-3 text-sm">
        <span className="text-muted">
          You have version {APP_VERSION}
          {u.checkedAt && ` · last checked ${new Date(u.checkedAt).toLocaleString()}`}
        </span>
        {u.update ? (
          <button className="btn-primary" onClick={() => api.openReleasePage(u.update!.url)}>
            Get version {u.update.version}
          </button>
        ) : (
          u.checkedAt && !u.error && !u.checking && <span className="chip bg-good/10 text-good">Up to date</span>
        )}
        <button className="btn-ghost" disabled={u.checking} onClick={u.checkNow}>
          {u.checking ? <Loader2 size={14} className="animate-spin" /> : <RefreshCw size={14} />} Check now
        </button>
        {u.error && <span className="text-warn">Couldn't check: {u.error}</span>}
      </div>
    </div>
  );
}
