import { Cloud } from "lucide-react";

/** Marks a file that lives in a OneDrive folder. */
export default function CloudTag() {
  return (
    <span className="chip bg-accent/10 text-accent shrink-0" title="In your OneDrive folder: deleting it also deletes it from OneDrive">
      <Cloud size={11} /> OneDrive
    </span>
  );
}
