import { Radar } from "lucide-react";
import { Empty } from "./ui";
import type { Page } from "../App";

export default function NeedScan({ go }: { go: (p: Page) => void }) {
  return (
    <Empty icon={<Radar size={26} />} title="Scan a drive first">
      This page uses the results of a scan.
      <div>
        <button className="btn-primary mt-5" onClick={() => go("home")}>
          Go to Home
        </button>
      </div>
    </Empty>
  );
}
