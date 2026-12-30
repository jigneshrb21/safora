import { apiRequest } from './apiClient';
import type {
  AdminDecisionResponse,
  AdminShopDetail,
  AdminShopSummary,
  ApprovalDecision,
  CreateShopFeeRequest,
  PagedResponse,
  ShopFeeRecord,
  ShopStatus,
  SignedUrlResponse,
} from './types';

export function listAdminShops(params: {
  status?: ShopStatus;
  page?: number;
  size?: number;
}): Promise<PagedResponse<AdminShopSummary>> {
  const qs = new URLSearchParams();
  if (params.status) qs.set('status', params.status);
  qs.set('page', String(params.page ?? 0));
  qs.set('size', String(params.size ?? 20));
  return apiRequest<PagedResponse<AdminShopSummary>>(`/admin/shops?${qs.toString()}`);
}

export function getAdminShopDetail(shopId: string): Promise<AdminShopDetail> {
  return apiRequest<AdminShopDetail>(`/admin/shops/${encodeURIComponent(shopId)}`);
}

/**
 * Fetches a short-lived signed URL for a private shop document.
 * Callers must NOT cache, persist, put into React state, or log the returned URL.
 */
export function getAdminDocumentSignedUrl(
  shopId: string,
  docId: string,
): Promise<SignedUrlResponse> {
  return apiRequest<SignedUrlResponse>(
    `/admin/shops/${encodeURIComponent(shopId)}/documents/${encodeURIComponent(docId)}/url`,
  );
}

export function submitAdminDecision(
  shopId: string,
  body: { decision: ApprovalDecision; reason: string | null },
): Promise<AdminDecisionResponse> {
  return apiRequest<AdminDecisionResponse>(
    `/admin/shops/${encodeURIComponent(shopId)}/decision`,
    { method: 'POST', body },
  );
}

export function listAdminShopFees(
  shopId: string,
  page = 0,
  size = 20,
): Promise<PagedResponse<ShopFeeRecord>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) });
  return apiRequest<PagedResponse<ShopFeeRecord>>(
    `/admin/shops/${encodeURIComponent(shopId)}/fees?${qs.toString()}`,
  );
}

export function createAdminShopFee(
  shopId: string,
  body: CreateShopFeeRequest,
): Promise<ShopFeeRecord> {
  return apiRequest<ShopFeeRecord>(
    `/admin/shops/${encodeURIComponent(shopId)}/fees`,
    { method: 'POST', body },
  );
}
