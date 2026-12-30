import { useEffect, useState } from 'react';
import QRCode from 'qrcode';
import { Alert, Button } from './ui';

export function QrPrintCard({
  shopName,
  walkInUrl,
  onClose,
}: {
  shopName: string;
  walkInUrl: string;
  onClose: () => void;
}) {
  const [svgDataUrl, setSvgDataUrl] = useState<string>('');
  const [qrError, setQrError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    let cancelled = false;
    QRCode.toString(walkInUrl, {
      type: 'svg',
      width: 280,
      margin: 2,
      color: { dark: '#14324A', light: '#FFFFFF' },
    })
      .then((svg) => {
        if (!cancelled) {
          setSvgDataUrl(`data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`);
          setQrError(null);
        }
      })
      .catch(() => {
        if (!cancelled) {
          setQrError('Could not generate the QR image. You can still share the link below.');
        }
      });
    return () => {
      cancelled = true;
    };
  }, [walkInUrl]);

  async function handleCopy() {
    try {
      await navigator.clipboard.writeText(walkInUrl);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2000);
    } catch {
      setCopied(false);
    }
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-[var(--ink)]/50 p-4 backdrop-blur-[2px]"
      role="dialog"
      aria-modal="true"
      aria-label="Counter QR code"
    >
      <div className="safora-qr-print-area w-full max-w-sm rounded-[20px] border border-[var(--line)] bg-white p-6 text-center shadow-xl">
        <p className="font-heading text-xs font-bold uppercase tracking-widest text-[var(--blue)]">
          Safora Walk-in QR
        </p>
        <h2 className="mt-1 font-heading text-2xl font-extrabold text-[var(--ink)]">{shopName}</h2>
        <p className="mt-1 text-sm text-[var(--mut)]">
          Scan with your phone camera to join the live wash queue — no app needed.
        </p>

        <div className="mx-auto my-5 flex min-h-[260px] max-w-[260px] items-center justify-center rounded-[16px] border border-[var(--line)] bg-white p-2">
          {qrError ? (
            <Alert tone="error">{qrError}</Alert>
          ) : svgDataUrl ? (
            <img
              src={svgDataUrl}
              alt={`QR code for ${shopName} walk-ins`}
              className="h-auto w-full"
            />
          ) : (
            <p className="text-sm text-[var(--mut)]">Generating QR...</p>
          )}
        </div>

        <p className="break-all rounded-[10px] bg-[var(--bg)] px-3 py-2 text-xs font-medium text-[var(--ink)]">
          {walkInUrl}
        </p>

        <div className="safora-no-print mt-5 flex flex-col gap-2">
          <Button type="button" onClick={() => window.print()}>
            Print QR poster
          </Button>
          <div className="grid grid-cols-2 gap-2">
            <Button type="button" variant="secondary" onClick={() => void handleCopy()}>
              {copied ? 'Copied!' : 'Copy link'}
            </Button>
            <Button type="button" variant="secondary" onClick={onClose}>
              Close
            </Button>
          </div>
        </div>
      </div>
    </div>
  );
}
