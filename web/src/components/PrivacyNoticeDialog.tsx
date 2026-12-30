import { Button, Card, StatusBadge } from './ui';

export function PrivacyNoticeContent() {
  return (
    <div className="space-y-4">
      <p className="text-sm text-[var(--mut)]">
        This notice is a placeholder draft for testing only and is not a final legal policy. Do not treat it as final
        terms.
      </p>

      <ul className="list-disc space-y-1.5 pl-5 text-sm text-[var(--ink)]">
        <li>Account details collected during signup: name, phone number, email address, and role.</li>
        <li>Login sessions use secure same-origin cookies so tokens are not stored in browser storage.</li>
        <li>Shop verification documents (when used by owners) are kept private; Aadhaar numbers are not collected.</li>
        <li>A finalized privacy notice will be published before public launch.</li>
      </ul>
    </div>
  );
}

export function PrivacyNoticeDialog({
  open,
  onClose,
}: {
  open: boolean;
  onClose: () => void;
}) {
  if (!open) {
    return null;
  }

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="privacy-draft-title"
      className="fixed inset-0 z-50 flex items-center justify-center bg-[#14324a]/45 p-4 backdrop-blur-[2px]"
      onClick={onClose}
    >
      <div onClick={(e) => e.stopPropagation()} className="w-full max-w-lg">
        <Card className="w-full space-y-4" animated>
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 id="privacy-draft-title" className="text-xl font-bold text-[var(--ink)]">
              Privacy Notice
            </h2>
            <StatusBadge tone="warn" label="Draft for testing" />
          </div>

          <PrivacyNoticeContent />

          <Button className="w-full" onClick={onClose}>
            Close notice
          </Button>
        </Card>
      </div>
    </div>
  );
}
