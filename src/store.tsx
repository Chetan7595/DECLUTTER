import { ReactNode, createContext, useCallback, useContext, useEffect, useState } from "react";
import { api, on, Drive, ScanProgress, ScanSummary } from "./api";

interface Store {
  drives: Drive[];
  summary: ScanSummary | null;
  scanning: boolean;
  progress: ScanProgress | null;
  /** Bumps after anything is deleted so pages reload their lists. */
  version: number;
  startScan: (root: string) => Promise<void>;
  cancel: () => void;
  changed: () => void;
}

const Ctx = createContext<Store>(null!);
export const useStore = () => useContext(Ctx);

export function StoreProvider({ children }: { children: ReactNode }) {
  const [drives, setDrives] = useState<Drive[]>([]);
  const [summary, setSummary] = useState<ScanSummary | null>(null);
  const [scanning, setScanning] = useState(false);
  const [progress, setProgress] = useState<ScanProgress | null>(null);
  const [version, setVersion] = useState(0);

  const loadDrives = useCallback(() => api.drives().then(setDrives).catch(() => {}), []);

  useEffect(() => {
    loadDrives();
    api.summary().then((s) => s && setSummary(s));
    const offs = [
      on<ScanProgress>("scan-progress", setProgress),
      on<ScanSummary>("scan-complete", (s) => {
        setSummary(s);
        setScanning(false);
        setProgress(null);
        setVersion((v) => v + 1);
        loadDrives();
      }),
    ];
    return () => offs.forEach((p) => p.then((off) => off()));
  }, [loadDrives]);

  const startScan = async (root: string) => {
    setScanning(true);
    setProgress({ files: 0, bytes: 0, dirs: 0, current: root });
    try {
      await api.startScan(root);
    } catch (e) {
      setScanning(false);
      throw e;
    }
  };

  const changed = () => {
    setVersion((v) => v + 1);
    api.summary().then((s) => s && setSummary(s));
    loadDrives();
  };

  return (
    <Ctx.Provider value={{ drives, summary, scanning, progress, version, startScan, cancel: () => api.cancel(), changed }}>
      {children}
    </Ctx.Provider>
  );
}
