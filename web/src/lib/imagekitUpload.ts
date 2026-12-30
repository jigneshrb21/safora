import { createMediaSignature, registerDocument, registerPhoto } from './partnerApi';
import type { DocumentKind, DocumentMetadata, PhotoKind, ShopPhoto } from './types';

export const MAX_UPLOAD_BYTES = 5 * 1024 * 1024;
export const ALLOWED_PHOTO_MIMES = ['image/jpeg', 'image/png', 'image/webp'] as const;
export const ALLOWED_DOCUMENT_MIMES = ['application/pdf', 'image/jpeg', 'image/png'] as const;

export function validateUploadFile(file: File, target: 'PHOTO' | 'DOCUMENT'): string | null {
  const allowed: readonly string[] =
    target === 'DOCUMENT' ? ALLOWED_DOCUMENT_MIMES : ALLOWED_PHOTO_MIMES;
  if (!allowed.includes(file.type)) {
    return target === 'DOCUMENT'
      ? 'Please choose a PDF, JPG, or PNG file.'
      : 'Please choose a JPG, PNG, or WebP image.';
  }
  if (file.size <= 0) {
    return 'This file appears to be empty.';
  }
  if (file.size > MAX_UPLOAD_BYTES) {
    return 'File must be 5 MB or smaller.';
  }
  return null;
}

interface ImageKitUploadResponse {
  fileId?: string;
  message?: string;
}

export async function uploadToImageKitV2(
  uploadUrl: string,
  auth: {
    token: string;
    fileName: string;
    folder: string;
    isPrivateFile: boolean;
    checks: string;
  },
  file: File,
  fetchImpl: typeof fetch = fetch,
): Promise<string> {
  const formData = new FormData();
  formData.append('file', file);
  formData.append('fileName', auth.fileName);
  formData.append('folder', auth.folder);
  // ImageKit Upload API V2 requires isPrivateFile as text "true"/"false" to match the signed JWT payload.
  formData.append('isPrivateFile', auth.isPrivateFile ? 'true' : 'false');
  formData.append('checks', auth.checks);
  formData.append('token', auth.token);

  const response = await fetchImpl(uploadUrl, {
    method: 'POST',
    body: formData,
  });

  let payload: ImageKitUploadResponse = {};
  try {
    payload = (await response.json()) as ImageKitUploadResponse;
  } catch {
    payload = {};
  }

  if (!response.ok || !payload.fileId) {
    throw new Error(payload.message ?? 'Upload to storage failed. Please try again.');
  }
  return payload.fileId;
}

export async function uploadAndRegisterPhoto(
  shopId: string,
  kind: PhotoKind,
  file: File,
  sortOrder?: number,
): Promise<ShopPhoto> {
  const validationError = validateUploadFile(file, 'PHOTO');
  if (validationError) {
    throw new Error(validationError);
  }
  const auth = await createMediaSignature(shopId, {
    target: 'PHOTO',
    kind,
    mimeType: file.type,
    sizeBytes: file.size,
  });
  const fileId = await uploadToImageKitV2(auth.uploadUrl, auth, file);
  return registerPhoto(shopId, { kind, imagekitFileId: fileId, sortOrder });
}

export async function uploadAndRegisterDocument(
  shopId: string,
  kind: DocumentKind,
  file: File,
): Promise<DocumentMetadata> {
  const validationError = validateUploadFile(file, 'DOCUMENT');
  if (validationError) {
    throw new Error(validationError);
  }
  const auth = await createMediaSignature(shopId, {
    target: 'DOCUMENT',
    kind,
    mimeType: file.type,
    sizeBytes: file.size,
  });
  const fileId = await uploadToImageKitV2(auth.uploadUrl, auth, file);
  return registerDocument(shopId, { kind, imagekitFileId: fileId });
}
