import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { AppShell } from '../components/AppShell';
import { LocationPickerMap } from '../components/LocationPickerMap';
import { PartnerStatusBanner } from '../components/PartnerStatusBanner';
import { ShopHoursEditor } from '../components/ShopHoursEditor';
import { ShopMediaEditor } from '../components/ShopMediaEditor';
import { ShopServicesEditor } from '../components/ShopServicesEditor';
import { Alert, Button, Card, Input, StatusBadge } from '../components/ui';
import { ApiError } from '../lib/apiClient';
import { SHOP_TYPE_LABELS } from '../lib/format';
import {
  createShop,
  getShopManage,
  listDocuments,
  listMyShops,
  resubmitShop,
  updateShop,
} from '../lib/partnerApi';
import { buildDefaultWeekHours, hasMandatoryRates } from '../lib/partnerHelpers';
import type { DocumentMetadata, OwnerShopSummary, ShopHourInput, ShopManageDetail, ShopType } from '../lib/types';

const STEPS = [
  { id: 1, label: 'Details & pin' },
  { id: 2, label: 'Hours & bays' },
  { id: 3, label: 'Rates & services' },
  { id: 4, label: 'Photo & proof' },
  { id: 5, label: 'Review & submit' },
] as const;

const DEFAULT_LAT = 18.5204;
const DEFAULT_LNG = 73.8567;

function OnboardingWizardInner({
  initialShop,
  shop,
  documents,
  refreshShopData,
}: {
  initialShop: OwnerShopSummary | ShopManageDetail | null;
  shop: ShopManageDetail | undefined;
  documents: DocumentMetadata[];
  refreshShopData: () => void;
}) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const shopId = initialShop?.id ?? null;

  const [step, setStep] = useState(1);
  const [name, setName] = useState(initialShop?.name ?? '');
  const [phone, setPhone] = useState(initialShop?.phone ?? '');
  const [address, setAddress] = useState(initialShop?.address ?? '');
  const [city, setCity] = useState(initialShop?.city ?? '');
  const [pinCode, setPinCode] = useState(initialShop?.pinCode ?? '');
  const [shopType, setShopType] = useState<ShopType>(initialShop?.shopType ?? 'CAR');
  const [gstin, setGstin] = useState(initialShop?.gstin ?? '');
  const [latitude, setLatitude] = useState(initialShop?.latitude ?? DEFAULT_LAT);
  const [longitude, setLongitude] = useState(initialShop?.longitude ?? DEFAULT_LNG);
  const [bays, setBays] = useState(initialShop?.bays ?? 2);
  const [hours, setHours] = useState<ShopHourInput[]>(() =>
    buildDefaultWeekHours(initialShop?.hours),
  );

  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submittedNotice, setSubmittedNotice] = useState<string | null>(null);

  const frontPhotoOk = Boolean(shop?.photos.some((p) => p.kind === 'FRONT'));
  const addressProofOk = documents.some((d) => d.kind === 'ADDRESS_PROOF');
  const ratesOk = shop ? hasMandatoryRates(shop.services, shop.shopType) : false;
  const canSubmit = Boolean(shopId && frontPhotoOk && addressProofOk && ratesOk);

  function validateStep1(): boolean {
    const errs: Record<string, string> = {};
    if (!name.trim()) errs.name = 'Enter your shop name.';
    if (!/^[0-9]{10}$/.test(phone.trim())) errs.phone = 'Enter a 10-digit phone number.';
    if (!address.trim()) errs.address = 'Enter the shop street address.';
    if (!city.trim()) errs.city = 'Enter your city.';
    if (!/^[0-9]{6}$/.test(pinCode.trim())) errs.pinCode = 'Enter a 6-digit PIN code.';
    setFieldErrors(errs);
    return Object.keys(errs).length === 0;
  }

  function validateStep2(): boolean {
    const errs: Record<string, string> = {};
    if (!Number.isInteger(bays) || bays < 1) errs.bays = 'Enter at least 1 washing bay.';
    for (const h of hours) {
      if (!h.closed && (!h.opensAt || !h.closesAt || h.closesAt <= h.opensAt)) {
        errs.hours = 'Closing time must be after opening time for every open day.';
        break;
      }
    }
    setFieldErrors(errs);
    return Object.keys(errs).length === 0;
  }

  async function saveDraftAndAdvance(nextStep: number) {
    setError(null);
    if (!validateStep1()) {
      setStep(1);
      return;
    }
    if (!validateStep2()) {
      return;
    }

    setSaving(true);
    try {
      const payload = {
        name: name.trim(),
        phone: phone.trim(),
        address: address.trim(),
        city: city.trim(),
        pinCode: pinCode.trim(),
        latitude,
        longitude,
        bays,
        shopType,
        gstin: gstin.trim() || null,
        hours,
      };

      if (!shopId) {
        await createShop(payload);
        await queryClient.invalidateQueries({ queryKey: ['partner', 'shops', 'mine'] });
      } else {
        await updateShop(shopId, payload);
        await Promise.all([
          queryClient.invalidateQueries({ queryKey: ['partner', 'shops', 'mine'] }),
          queryClient.invalidateQueries({ queryKey: ['partner', 'shop', shopId, 'manage'] }),
        ]);
      }
      setStep(nextStep);
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
        setFieldErrors(err.fields);
      } else {
        setError('Could not save your shop details. Please try again.');
      }
    } finally {
      setSaving(false);
    }
  }

  async function handleSubmitForReview() {
    if (!shopId) return;
    setError(null);
    setSubmittedNotice(null);
    setSaving(true);
    try {
      await resubmitShop(shopId);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['partner', 'shops', 'mine'] }),
        queryClient.invalidateQueries({ queryKey: ['partner', 'shop', shopId, 'manage'] }),
      ]);
      setSubmittedNotice('Your shop has been submitted for admin review.');
    } catch (err) {
      setError(
        err instanceof ApiError
          ? err.message
          : 'Could not submit shop for review. Please try again.',
      );
    } finally {
      setSaving(false);
    }
  }

  const currentStatus = shop?.status ?? initialShop?.status ?? null;
  const currentReason = shop?.latestStatusReason ?? initialShop?.latestStatusReason ?? null;

  return (
    <div className="space-y-5">
      {currentStatus && <PartnerStatusBanner status={currentStatus} reason={currentReason} />}

      {submittedNotice && (
        <Alert tone="success" title="Submitted">
          <div className="space-y-2">
            <p>{submittedNotice}</p>
            <Button type="button" variant="secondary" onClick={() => navigate('/partner')}>
              Go to workspace
            </Button>
          </div>
        </Alert>
      )}

      <nav aria-label="Registration steps" className="grid grid-cols-5 gap-1.5 sm:gap-2">
        {STEPS.map((s) => {
          const active = step === s.id;
          const unlocked = s.id <= 2 || Boolean(shopId);
          return (
            <button
              key={s.id}
              type="button"
              disabled={!unlocked}
              onClick={() => unlocked && setStep(s.id)}
              className={`min-h-[48px] rounded-[12px] border px-2 py-2 text-center text-xs font-semibold transition-colors sm:text-sm ${
                active
                  ? 'border-[var(--blue)] bg-[var(--blue)] text-white'
                  : unlocked
                    ? 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                    : 'cursor-not-allowed border-[var(--line)] bg-white/60 text-[var(--mut)]'
              }`}
            >
              <span className="block font-extrabold">{s.id}</span>
              <span className="hidden sm:block">{s.label}</span>
            </button>
          );
        })}
      </nav>

      {error && <Alert tone="error">{error}</Alert>}

      {step === 1 && (
        <Card className="space-y-4">
          <div>
            <h2 className="text-lg font-bold text-[var(--ink)]">1. Shop details &amp; map pin</h2>
            <p className="text-sm text-[var(--mut)]">
              {shopId
                ? 'Updating your saved shop draft — no duplicate shop will be created.'
                : 'Tell customers who you are and where to find you.'}
            </p>
          </div>

          <div className="grid gap-3 sm:grid-cols-2">
            <Input
              label="Shop name"
              value={name}
              onChange={(e) => setName(e.target.value)}
              error={fieldErrors.name}
              placeholder="e.g. Aqua Shine Wash"
              required
            />
            <Input
              label="Shop phone (10 digits)"
              inputMode="numeric"
              maxLength={10}
              value={phone}
              onChange={(e) => setPhone(e.target.value.replace(/\D/g, ''))}
              error={fieldErrors.phone}
              placeholder="9876543210"
              required
            />
          </div>

          <Input
            label="Street address"
            value={address}
            onChange={(e) => setAddress(e.target.value)}
            error={fieldErrors.address}
            placeholder="Shop 12, MG Road"
            required
          />

          <div className="grid gap-3 sm:grid-cols-3">
            <Input
              label="City"
              value={city}
              onChange={(e) => setCity(e.target.value)}
              error={fieldErrors.city}
              placeholder="Pune"
              required
            />
            <Input
              label="PIN code"
              inputMode="numeric"
              maxLength={6}
              value={pinCode}
              onChange={(e) => setPinCode(e.target.value.replace(/\D/g, ''))}
              error={fieldErrors.pinCode}
              placeholder="411001"
              required
            />
            <label className="block space-y-1.5">
              <span className="text-sm font-semibold text-[var(--ink)]">Vehicles served</span>
              <select
                value={shopType}
                onChange={(e) => setShopType(e.target.value as ShopType)}
                className="safora-input min-h-[44px] w-full rounded-[11px] border border-[var(--line)] bg-white px-3 text-sm text-[var(--ink)]"
              >
                {(['BIKE', 'CAR', 'BOTH'] as ShopType[]).map((t) => (
                  <option key={t} value={t}>
                    {SHOP_TYPE_LABELS[t]}
                  </option>
                ))}
              </select>
            </label>
          </div>

          <Input
            label="GSTIN (optional)"
            value={gstin}
            onChange={(e) => setGstin(e.target.value.toUpperCase())}
            placeholder="Optional 15-character GST number"
            maxLength={15}
          />

          <div className="space-y-2 pt-2">
            <h3 className="text-sm font-bold text-[var(--ink)]">Map pin</h3>
            <LocationPickerMap
              latitude={latitude}
              longitude={longitude}
              onChange={(lat, lng) => {
                setLatitude(lat);
                setLongitude(lng);
              }}
            />
          </div>

          <div className="flex justify-end pt-2">
            <Button
              type="button"
              onClick={() => {
                if (validateStep1()) {
                  setError(null);
                  setStep(2);
                }
              }}
            >
              Next: Hours &amp; bays
            </Button>
          </div>
        </Card>
      )}

      {step === 2 && (
        <Card className="space-y-4">
          <div>
            <h2 className="text-lg font-bold text-[var(--ink)]">2. Opening hours &amp; washing bays</h2>
            <p className="text-sm text-[var(--mut)]">
              All times are in IST. Bays control how many vehicles can be washed at the same time.
            </p>
          </div>

          <div className="max-w-xs">
            <Input
              label="Number of washing bays"
              type="number"
              inputMode="numeric"
              min="1"
              value={String(bays)}
              error={fieldErrors.bays}
              onChange={(e) => setBays(Math.max(1, Number(e.target.value) || 1))}
            />
          </div>

          {fieldErrors.hours && <Alert tone="error">{fieldErrors.hours}</Alert>}

          <ShopHoursEditor hours={hours} onChange={setHours} disabled={saving} />

          <div className="flex flex-wrap justify-between gap-2 pt-2">
            <Button type="button" variant="secondary" disabled={saving} onClick={() => setStep(1)}>
              Back
            </Button>
            <Button type="button" isLoading={saving} onClick={() => void saveDraftAndAdvance(3)}>
              {shopId ? 'Save & continue' : 'Create draft & continue'}
            </Button>
          </div>
        </Card>
      )}

      {step === 3 && shopId && shop && (
        <Card className="space-y-4">
          <div>
            <h2 className="text-lg font-bold text-[var(--ink)]">3. Mandatory rates &amp; custom services</h2>
            <p className="text-sm text-[var(--mut)]">
              Prices are in rupees and include any GST. Customers pay your shop directly.
            </p>
          </div>

          <ShopServicesEditor
            shopId={shopId}
            shopType={shop.shopType}
            services={shop.services}
            onChanged={refreshShopData}
          />

          <div className="flex flex-wrap justify-between gap-2 pt-2">
            <Button type="button" variant="secondary" onClick={() => setStep(2)}>
              Back
            </Button>
            <Button type="button" onClick={() => setStep(4)}>
              Next: Photo &amp; proof
            </Button>
          </div>
        </Card>
      )}

      {step === 4 && shopId && shop && (
        <Card className="space-y-4">
          <div>
            <h2 className="text-lg font-bold text-[var(--ink)]">4. Front photo &amp; address proof</h2>
            <p className="text-sm text-[var(--mut)]">
              Upload a clear shop front photo and your address proof. Owner ID and GST proof are optional.
            </p>
          </div>

          <ShopMediaEditor
            shopId={shopId}
            shopStatus={shop.status}
            photos={shop.photos}
            documents={documents}
            onChanged={refreshShopData}
          />

          <div className="flex flex-wrap justify-between gap-2 pt-2">
            <Button type="button" variant="secondary" onClick={() => setStep(3)}>
              Back
            </Button>
            <Button type="button" onClick={() => setStep(5)}>
              Next: Review &amp; submit
            </Button>
          </div>
        </Card>
      )}

      {step === 5 && shopId && shop && (
        <Card className="space-y-4">
          <div>
            <h2 className="text-lg font-bold text-[var(--ink)]">5. Review &amp; submit for approval</h2>
            <p className="text-sm text-[var(--mut)]">
              Check that every required item below is complete before submitting.
            </p>
          </div>

          <div className="space-y-2.5">
            <div className="flex items-center justify-between rounded-[12px] border border-[var(--line)] bg-[var(--bg)] px-3.5 py-3">
              <span className="text-sm font-semibold text-[var(--ink)]">Details, map pin, hours &amp; bays</span>
              <StatusBadge tone="ok" label="Saved" />
            </div>
            <div className="flex items-center justify-between rounded-[12px] border border-[var(--line)] bg-[var(--bg)] px-3.5 py-3">
              <span className="text-sm font-semibold text-[var(--ink)]">Mandatory rates</span>
              <StatusBadge tone={ratesOk ? 'ok' : 'warn'} label={ratesOk ? 'Complete' : 'Missing'} />
            </div>
            <div className="flex items-center justify-between rounded-[12px] border border-[var(--line)] bg-[var(--bg)] px-3.5 py-3">
              <span className="text-sm font-semibold text-[var(--ink)]">Shop front photo</span>
              <StatusBadge tone={frontPhotoOk ? 'ok' : 'warn'} label={frontPhotoOk ? 'Uploaded' : 'Missing'} />
            </div>
            <div className="flex items-center justify-between rounded-[12px] border border-[var(--line)] bg-[var(--bg)] px-3.5 py-3">
              <span className="text-sm font-semibold text-[var(--ink)]">Address proof document</span>
              <StatusBadge tone={addressProofOk ? 'ok' : 'warn'} label={addressProofOk ? 'Uploaded' : 'Missing'} />
            </div>
          </div>

          <dl className="grid gap-2 rounded-[14px] border border-[var(--line)] p-4 text-sm sm:grid-cols-2">
            <div>
              <dt className="text-[var(--mut)]">Shop</dt>
              <dd className="font-semibold text-[var(--ink)]">{shop.name}</dd>
            </div>
            <div>
              <dt className="text-[var(--mut)]">Phone</dt>
              <dd className="font-semibold text-[var(--ink)]">{shop.phone}</dd>
            </div>
            <div>
              <dt className="text-[var(--mut)]">Address</dt>
              <dd className="font-semibold text-[var(--ink)]">
                {shop.address}, {shop.city} - {shop.pinCode}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--mut)]">Type &amp; bays</dt>
              <dd className="font-semibold text-[var(--ink)]">
                {SHOP_TYPE_LABELS[shop.shopType]} · {shop.bays} bay{shop.bays === 1 ? '' : 's'}
              </dd>
            </div>
          </dl>

          <div className="flex flex-wrap justify-between gap-2 pt-2">
            <Button type="button" variant="secondary" disabled={saving} onClick={() => setStep(4)}>
              Back
            </Button>
            {shop.status === 'PENDING' || shop.status === 'REJECTED' ? (
              <Button
                type="button"
                isLoading={saving}
                disabled={!canSubmit}
                onClick={() => void handleSubmitForReview()}
              >
                {shop.status === 'REJECTED' ? 'Resubmit for review' : 'Submit for review'}
              </Button>
            ) : (
              <Button type="button" onClick={() => navigate('/partner')}>
                Go to workspace
              </Button>
            )}
          </div>
        </Card>
      )}
    </div>
  );
}

export function PartnerOnboardingPage() {
  const queryClient = useQueryClient();

  const mineQuery = useQuery({
    queryKey: ['partner', 'shops', 'mine'],
    queryFn: listMyShops,
  });

  const existingShop = mineQuery.data?.items[0] ?? null;
  const shopId = existingShop?.id ?? null;

  const manageQuery = useQuery({
    queryKey: ['partner', 'shop', shopId, 'manage'],
    queryFn: () => getShopManage(shopId!),
    enabled: Boolean(shopId),
  });

  const docsQuery = useQuery({
    queryKey: ['partner', 'shop', shopId, 'documents'],
    queryFn: () => listDocuments(shopId!),
    enabled: Boolean(shopId),
  });

  function refreshShopData() {
    if (!shopId) return;
    void queryClient.invalidateQueries({ queryKey: ['partner', 'shop', shopId, 'manage'] });
    void queryClient.invalidateQueries({ queryKey: ['partner', 'shop', shopId, 'documents'] });
    void queryClient.invalidateQueries({ queryKey: ['partner', 'shops', 'mine'] });
  }

  if (mineQuery.isLoading || (shopId && manageQuery.isLoading && !manageQuery.data)) {
    return (
      <AppShell title="Shop registration" description="Loading your shop setup...">
        <Card className="space-y-3" aria-busy="true">
          <div className="h-5 w-48 animate-pulse rounded bg-[var(--sky-soft)]" />
          <div className="h-24 w-full animate-pulse rounded bg-[var(--sky-soft)]" />
        </Card>
      </AppShell>
    );
  }

  if (mineQuery.isError) {
    return (
      <AppShell title="Shop registration">
        <Alert tone="error" title="Could not load shop setup">
          <div className="space-y-2">
            <p>{mineQuery.error instanceof ApiError ? mineQuery.error.message : 'Please try again.'}</p>
            <Button type="button" variant="secondary" onClick={() => void mineQuery.refetch()}>
              Try again
            </Button>
          </div>
        </Alert>
      </AppShell>
    );
  }

  const initialShop = manageQuery.data ?? existingShop ?? null;

  return (
    <AppShell
      title={shopId ? 'Complete shop registration' : 'Register your shop'}
      description="Complete these 5 simple steps to list your wash shop on Safora."
      actions={
        shopId ? (
          <Link
            to="/partner"
            className="inline-flex min-h-[44px] items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
          >
            Back to queue
          </Link>
        ) : undefined
      }
    >
      <OnboardingWizardInner
        key={initialShop?.id ?? 'new'}
        initialShop={initialShop}
        shop={manageQuery.data}
        documents={docsQuery.data?.items ?? []}
        refreshShopData={refreshShopData}
      />
    </AppShell>
  );
}
