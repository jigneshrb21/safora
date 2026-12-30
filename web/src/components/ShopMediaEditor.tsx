import { useState } from 'react';
import { ApiError } from '../lib/apiClient';
import { DOCUMENT_KIND_LABELS, formatBytes } from '../lib/format';
import { uploadAndRegisterDocument, uploadAndRegisterPhoto } from '../lib/imagekitUpload';
import { deleteDocument, deletePhoto, getDocumentSignedUrl } from '../lib/partnerApi';
import type { DocumentKind, DocumentMetadata, ManageShopPhoto, PhotoKind, ShopStatus } from '../lib/types';
import { ConfirmDialog } from './ConfirmDialog';
import { Alert, Button, Card, StatusBadge } from './ui';

export function ShopMediaEditor({
  shopId,
  shopStatus,
  photos,
  documents,
  onChanged,
  showOptional = true,
}: {
  shopId: string;
  shopStatus: ShopStatus;
  photos: ManageShopPhoto[];
  documents: DocumentMetadata[];
  onChanged: () => void;
  showOptional?: boolean;
}) {
  const [busyKey, setBusyKey] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<
    | { type: 'photo'; id: string; label: string }
    | { type: 'doc'; id: string; label: string }
    | null
  >(null);

  const frontPhoto = photos.find((p) => p.kind === 'FRONT');
  const galleryPhotos = photos.filter((p) => p.kind === 'GALLERY');
  const isApproved = shopStatus === 'APPROVED';

  async function handlePhotoUpload(kind: PhotoKind, file: File | undefined, input?: HTMLInputElement) {
    if (!file) return;
    setError(null);
    setNotice(null);
    setBusyKey(`photo-${kind}`);
    try {
      await uploadAndRegisterPhoto(shopId, kind, file, kind === 'FRONT' ? 0 : galleryPhotos.length + 1);
      setNotice(kind === 'FRONT' ? 'Shop front photo uploaded.' : 'Gallery photo uploaded.');
      onChanged();
    } catch (err) {
      setError(
        err instanceof ApiError || err instanceof Error
          ? err.message
          : 'Could not upload photo. Please try again.',
      );
    } finally {
      setBusyKey(null);
      if (input) input.value = '';
    }
  }

  async function handleDocumentUpload(kind: DocumentKind, file: File | undefined, input?: HTMLInputElement) {
    if (!file) return;
    setError(null);
    setNotice(null);
    setBusyKey(`doc-${kind}`);
    try {
      await uploadAndRegisterDocument(shopId, kind, file);
      setNotice(
        kind === 'ADDRESS_PROOF' && isApproved
          ? 'Address proof replaced. Your shop is now back in Pending review.'
          : `${DOCUMENT_KIND_LABELS[kind].split(' (')[0]} uploaded securely.`,
      );
      onChanged();
    } catch (err) {
      setError(
        err instanceof ApiError || err instanceof Error
          ? err.message
          : 'Could not upload document. Please try again.',
      );
    } finally {
      setBusyKey(null);
      if (input) input.value = '';
    }
  }

  async function handleViewDocument(doc: DocumentMetadata) {
    setError(null);
    setBusyKey(`view-${doc.id}`);
    try {
      const signed = await getDocumentSignedUrl(shopId, doc.id);
      window.open(signed.url, '_blank', 'noopener,noreferrer');
    } catch (err) {
      setError(
        err instanceof ApiError
          ? err.message
          : 'Could not open document link. Please try again.',
      );
    } finally {
      setBusyKey(null);
    }
  }

  async function handleConfirmDelete() {
    if (!deleteTarget) return;
    setError(null);
    setNotice(null);
    setBusyKey(`del-${deleteTarget.id}`);
    try {
      if (deleteTarget.type === 'photo') {
        await deletePhoto(shopId, deleteTarget.id);
        setNotice('Photo removed.');
      } else {
        await deleteDocument(shopId, deleteTarget.id);
        setNotice('Document removed.');
      }
      setDeleteTarget(null);
      onChanged();
    } catch (err) {
      setError(
        err instanceof ApiError
          ? err.message
          : 'Could not delete item. Please try again.',
      );
    } finally {
      setBusyKey(null);
    }
  }

  const docKinds: DocumentKind[] = showOptional
    ? ['ADDRESS_PROOF', 'OWNER_ID', 'GST_PROOF']
    : ['ADDRESS_PROOF'];

  return (
    <div className="space-y-5">
      {error && <Alert tone="error">{error}</Alert>}
      {notice && <Alert tone="success">{notice}</Alert>}

      <Alert tone="info" title="Privacy reminder">
        Never enter or upload Aadhaar numbers. Documents are stored privately and opened only with short-lived links by you and Safora admins. Max file size: 5 MB.
      </Alert>

      {/* Shop Front Photo */}
      <Card className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 className="text-base font-bold text-[var(--ink)]">Shop front photo</h3>
            <p className="text-xs text-[var(--mut)]">JPG, PNG, or WebP · Max 5 MB · Shown to customers</p>
          </div>
          <StatusBadge
            tone={frontPhoto ? 'ok' : 'warn'}
            label={frontPhoto ? 'Uploaded' : 'Required'}
          />
        </div>

        {frontPhoto && (
          <img
            src={frontPhoto.url}
            alt="Shop front"
            className="h-44 w-full rounded-[12px] border border-[var(--line)] object-cover sm:w-80"
          />
        )}

        <div className="flex flex-wrap items-center gap-2">
          <label className="safora-btn-primary inline-flex min-h-[44px] cursor-pointer items-center justify-center rounded-[11px] px-4 text-sm font-semibold">
            <input
              type="file"
              accept="image/jpeg,image/png,image/webp"
              className="sr-only"
              disabled={busyKey !== null}
              aria-label={frontPhoto ? 'Replace front photo' : 'Upload front photo'}
              onChange={(e) => handlePhotoUpload('FRONT', e.target.files?.[0], e.currentTarget)}
            />
            {busyKey === 'photo-FRONT'
              ? 'Uploading...'
              : frontPhoto
                ? 'Replace front photo'
                : 'Upload front photo'}
          </label>
          {frontPhoto && !isApproved && (
            <Button
              type="button"
              variant="danger"
              disabled={busyKey !== null}
              onClick={() =>
                setDeleteTarget({ type: 'photo', id: frontPhoto.id, label: 'front photo' })
              }
            >
              Remove
            </Button>
          )}
        </div>
      </Card>

      {/* Gallery Photos */}
      {showOptional && (
        <Card className="space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h3 className="text-base font-bold text-[var(--ink)]">Gallery photos (optional)</h3>
              <p className="text-xs text-[var(--mut)]">Show washing bays or waiting area · Max 10 total photos</p>
            </div>
            <label className="inline-flex min-h-[44px] cursor-pointer items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] hover:bg-[var(--sky-soft)]">
              <input
                type="file"
                accept="image/jpeg,image/png,image/webp"
                className="sr-only"
                disabled={busyKey !== null}
                aria-label="Add gallery photo"
                onChange={(e) => handlePhotoUpload('GALLERY', e.target.files?.[0], e.currentTarget)}
              />
              {busyKey === 'photo-GALLERY' ? 'Uploading...' : '+ Add gallery photo'}
            </label>
          </div>

          {galleryPhotos.length === 0 ? (
            <p className="text-sm text-[var(--mut)]">No gallery photos added yet.</p>
          ) : (
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
              {galleryPhotos.map((photo) => (
                <div key={photo.id} className="space-y-2 rounded-[12px] border border-[var(--line)] bg-[var(--bg)] p-2">
                  <img
                    src={photo.url}
                    alt="Shop gallery"
                    className="h-28 w-full rounded-[8px] object-cover"
                  />
                  <Button
                    type="button"
                    variant="danger"
                    className="!min-h-[44px] w-full !text-xs"
                    disabled={busyKey !== null}
                    onClick={() =>
                      setDeleteTarget({ type: 'photo', id: photo.id, label: 'gallery photo' })
                    }
                  >
                    Remove
                  </Button>
                </div>
              ))}
            </div>
          )}
        </Card>
      )}

      {/* Private Verification Documents */}
      <div className="space-y-3">
        <h3 className="text-base font-bold text-[var(--ink)]">Private verification documents</h3>
        {docKinds.map((kind) => {
          const matching = documents.filter((d) => d.kind === kind);
          const isRequired = kind === 'ADDRESS_PROOF';
          return (
            <Card key={kind} className="space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <h4 className="text-sm font-bold text-[var(--ink)]">{DOCUMENT_KIND_LABELS[kind]}</h4>
                  <p className="text-xs text-[var(--mut)]">
                    PDF, JPG, or PNG · Max 5 MB · Stored privately
                    {isRequired && isApproved ? ' · Replacing resets shop to Pending review' : ''}
                  </p>
                </div>
                <StatusBadge
                  tone={matching.length > 0 ? 'ok' : isRequired ? 'warn' : 'neutral'}
                  label={matching.length > 0 ? 'Uploaded' : isRequired ? 'Required' : 'Optional'}
                />
              </div>

              {matching.map((doc) => (
                <div
                  key={doc.id}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-[12px] border border-[var(--line)] bg-[var(--bg)] px-3 py-2"
                >
                  <div className="text-xs text-[var(--mut)]">
                    <span className="font-semibold text-[var(--ink)]">{doc.mimeType}</span>
                    {doc.sizeBytes ? ` · ${formatBytes(doc.sizeBytes)}` : ''}
                  </div>
                  <div className="flex flex-wrap gap-2">
                    <Button
                      type="button"
                      variant="secondary"
                      className="!px-3 !text-xs"
                      isLoading={busyKey === `view-${doc.id}`}
                      onClick={() => handleViewDocument(doc)}
                    >
                      View
                    </Button>
                    {!(isRequired && isApproved && matching.length <= 1) && (
                      <Button
                        type="button"
                        variant="danger"
                        className="!px-3 !text-xs"
                        disabled={busyKey !== null}
                        onClick={() =>
                          setDeleteTarget({
                            type: 'doc',
                            id: doc.id,
                            label: DOCUMENT_KIND_LABELS[kind].split(' (')[0].toLowerCase(),
                          })
                        }
                      >
                        Remove
                      </Button>
                    )}
                  </div>
                </div>
              ))}

              <label className="inline-flex min-h-[44px] cursor-pointer items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] hover:bg-[var(--sky-soft)]">
                <input
                  type="file"
                  accept="application/pdf,image/jpeg,image/png"
                  className="sr-only"
                  disabled={busyKey !== null}
                  aria-label={`${matching.length > 0 ? 'Replace' : 'Upload'} ${DOCUMENT_KIND_LABELS[kind]}`}
                  onChange={(e) => handleDocumentUpload(kind, e.target.files?.[0], e.currentTarget)}
                />
                {busyKey === `doc-${kind}`
                  ? 'Uploading...'
                  : matching.length > 0
                    ? `Replace ${DOCUMENT_KIND_LABELS[kind].split(' (')[0]}`
                    : `Upload ${DOCUMENT_KIND_LABELS[kind].split(' (')[0]}`}
              </label>
            </Card>
          );
        })}
      </div>

      <ConfirmDialog
        open={deleteTarget !== null}
        title="Remove file?"
        description={
          deleteTarget
            ? `Are you sure you want to remove this ${deleteTarget.label}?`
            : undefined
        }
        confirmLabel="Remove"
        confirmVariant="danger"
        loading={deleteTarget !== null && busyKey === `del-${deleteTarget.id}`}
        onConfirm={handleConfirmDelete}
        onClose={() => setDeleteTarget(null)}
      />
    </div>
  );
}
