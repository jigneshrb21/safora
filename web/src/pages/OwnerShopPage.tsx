import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { AppShell } from '../components/AppShell';
import { LocationPickerMap } from '../components/LocationPickerMap';
import { PartnerStatusBanner } from '../components/PartnerStatusBanner';
import { ShopHoursEditor } from '../components/ShopHoursEditor';
import { ShopMediaEditor } from '../components/ShopMediaEditor';
import { ShopServicesEditor } from '../components/ShopServicesEditor';
import { Alert, Button, Card, Input } from '../components/ui';
import { ApiError } from '../lib/apiClient';
import { SHOP_TYPE_LABELS } from '../lib/format';
import { getShopManage, listDocuments, listMyShops, updateShop } from '../lib/partnerApi';
import { buildDefaultWeekHours } from '../lib/partnerHelpers';
import type { ShopHourInput, ShopManageDetail, ShopType } from '../lib/types';

type ShopTab = 'details' | 'services' | 'media';

function DetailsForm({
  shop,
  onSaved,
}: {
  shop: ShopManageDetail;
  onSaved: () => void;
}) {
  const [name, setName] = useState(shop.name);
  const [phone, setPhone] = useState(shop.phone);
  const [address, setAddress] = useState(shop.address);
  const [city, setCity] = useState(shop.city);
  const [pinCode, setPinCode] = useState(shop.pinCode);
  const [shopType, setShopType] = useState<ShopType>(shop.shopType);
  const [gstin, setGstin] = useState(shop.gstin ?? '');
  const [latitude, setLatitude] = useState(shop.latitude);
  const [longitude, setLongitude] = useState(shop.longitude);
  const [bays, setBays] = useState(shop.bays);
  const [hours, setHours] = useState<ShopHourInput[]>(() => buildDefaultWeekHours(shop.hours));

  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [notice, setNotice] = useState<string | null>(null);

  async function handleSave(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    setNotice(null);
    setFieldErrors({});

    if (!name.trim() || !address.trim() || !city.trim()) {
      setError('Shop name, address, and city are required.');
      return;
    }
    if (!/^[0-9]{10}$/.test(phone.trim())) {
      setFieldErrors({ phone: 'Enter a 10-digit phone number.' });
      return;
    }
    if (!/^[0-9]{6}$/.test(pinCode.trim())) {
      setFieldErrors({ pinCode: 'Enter a 6-digit PIN code.' });
      return;
    }
    if (!Number.isInteger(bays) || bays < 1) {
      setFieldErrors({ bays: 'Enter at least 1 bay.' });
      return;
    }

    setSaving(true);
    try {
      const updated = await updateShop(shop.id, {
        name: name.trim(),
        phone: phone.trim(),
        address: address.trim(),
        city: city.trim(),
        pinCode: pinCode.trim(),
        latitude,
        longitude,
        bays,
        shopType,
        openState: shop.openState,
        gstin: gstin.trim() || null,
        hours,
      });
      setNotice(
        updated.status === 'PENDING' && shop.status === 'APPROVED'
          ? 'Shop updated. Because key details changed, it is now back in Pending review.'
          : 'Shop details saved.',
      );
      onSaved();
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
        setFieldErrors(err.fields);
      } else {
        setError('Could not save shop details. Please try again.');
      }
    } finally {
      setSaving(false);
    }
  }

  return (
    <form onSubmit={handleSave} className="space-y-4">
      {shop.status === 'APPROVED' && (
        <Alert tone="warning" title="Re-approval notice">
          Changing shop name, address, PIN code, map pin, or vehicle type resets your shop to Pending review until an admin approves it again.
        </Alert>
      )}
      {error && <Alert tone="error">{error}</Alert>}
      {notice && <Alert tone="success">{notice}</Alert>}

      <Card className="space-y-4">
        <div className="grid gap-3 sm:grid-cols-2">
          <Input
            label="Shop name"
            value={name}
            onChange={(e) => setName(e.target.value)}
            error={fieldErrors.name}
            required
          />
          <Input
            label="Shop phone (10 digits)"
            inputMode="numeric"
            maxLength={10}
            value={phone}
            onChange={(e) => setPhone(e.target.value.replace(/\D/g, ''))}
            error={fieldErrors.phone}
            required
          />
        </div>

        <Input
          label="Street address"
          value={address}
          onChange={(e) => setAddress(e.target.value)}
          error={fieldErrors.address}
          required
        />

        <div className="grid gap-3 sm:grid-cols-3">
          <Input
            label="City"
            value={city}
            onChange={(e) => setCity(e.target.value)}
            error={fieldErrors.city}
            required
          />
          <Input
            label="PIN code"
            inputMode="numeric"
            maxLength={6}
            value={pinCode}
            onChange={(e) => setPinCode(e.target.value.replace(/\D/g, ''))}
            error={fieldErrors.pinCode}
            required
          />
          <label className="block space-y-1.5">
            <span className="text-sm font-semibold text-[var(--ink)]">Vehicles served</span>
            <select
              value={shopType}
              onChange={(e) => setShopType(e.target.value as ShopType)}
              className="min-h-[44px] w-full rounded-[11px] border border-[var(--line)] bg-white px-3 text-sm text-[var(--ink)]"
            >
              {(['BIKE', 'CAR', 'BOTH'] as ShopType[]).map((t) => (
                <option key={t} value={t}>
                  {SHOP_TYPE_LABELS[t]}
                </option>
              ))}
            </select>
          </label>
        </div>

        <div className="grid gap-3 sm:grid-cols-2">
          <Input
            label="Washing bays"
            type="number"
            inputMode="numeric"
            min="1"
            value={String(bays)}
            error={fieldErrors.bays}
            onChange={(e) => setBays(Math.max(1, Number(e.target.value) || 1))}
          />
          <Input
            label="GSTIN (optional)"
            value={gstin}
            maxLength={15}
            onChange={(e) => setGstin(e.target.value.toUpperCase())}
          />
        </div>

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
      </Card>

      <Card className="space-y-3">
        <h3 className="text-base font-bold text-[var(--ink)]">Opening hours (IST)</h3>
        <ShopHoursEditor hours={hours} onChange={setHours} disabled={saving} />
      </Card>

      <div className="flex justify-end">
        <Button type="submit" isLoading={saving} className="min-h-[48px] px-6">
          Save shop details
        </Button>
      </div>
    </form>
  );
}

export function OwnerShopPage() {
  const queryClient = useQueryClient();
  const [tab, setTab] = useState<ShopTab>('details');

  const mineQuery = useQuery({
    queryKey: ['partner', 'shops', 'mine'],
    queryFn: listMyShops,
  });

  const shopId = mineQuery.data?.items[0]?.id ?? null;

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

  function refresh() {
    if (!shopId) return;
    void queryClient.invalidateQueries({ queryKey: ['partner', 'shops', 'mine'] });
    void queryClient.invalidateQueries({ queryKey: ['partner', 'shop', shopId, 'manage'] });
    void queryClient.invalidateQueries({ queryKey: ['partner', 'shop', shopId, 'documents'] });
  }

  if (mineQuery.isLoading || (shopId && manageQuery.isLoading)) {
    return (
      <AppShell title="My shop" description="Loading shop settings...">
        <Card className="h-32 animate-pulse bg-[var(--sky-soft)]" aria-busy="true">{null}</Card>
      </AppShell>
    );
  }

  if (mineQuery.isError || manageQuery.isError) {
    return (
      <AppShell title="My shop">
        <Alert tone="error" title="Could not load shop">
          <div className="space-y-2">
            <p>Please try again.</p>
            <Button type="button" variant="secondary" onClick={refresh}>
              Try again
            </Button>
          </div>
        </Alert>
      </AppShell>
    );
  }

  if (!shopId || !manageQuery.data) {
    return (
      <AppShell title="My shop" description="Register your shop first to manage details, rates, and photos.">
        <Card className="space-y-3 text-center">
          <p className="text-sm text-[var(--mut)]">You have not created a shop yet.</p>
          <Link
            to="/partner/onboarding"
            className="safora-btn-primary inline-flex min-h-[48px] items-center justify-center rounded-[11px] px-5 text-sm font-semibold no-underline"
          >
            Register your shop
          </Link>
        </Card>
      </AppShell>
    );
  }

  const shop = manageQuery.data;

  return (
    <AppShell title="My shop" description="Update shop details, service rates, photos, and verification documents.">
      <div className="space-y-4">
        <PartnerStatusBanner
          status={shop.status}
          reason={shop.latestStatusReason}
          showAction={shop.status === 'PENDING' || shop.status === 'REJECTED'}
        />

        <div className="grid grid-cols-3 gap-2" role="tablist" aria-label="Shop management tabs">
          {(
            [
              { id: 'details', label: 'Details & hours' },
              { id: 'services', label: 'Rates & services' },
              { id: 'media', label: 'Photos & docs' },
            ] as const
          ).map((item) => (
            <button
              key={item.id}
              type="button"
              role="tab"
              aria-selected={tab === item.id}
              onClick={() => setTab(item.id)}
              className={`min-h-[48px] rounded-[12px] border px-2 text-xs font-bold transition-colors sm:text-sm ${
                tab === item.id
                  ? 'border-[var(--blue)] bg-[var(--blue)] text-white'
                  : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
              }`}
            >
              {item.label}
            </button>
          ))}
        </div>

        {tab === 'details' && <DetailsForm key={`${shop.id}-${shop.status}-${shop.bays}`} shop={shop} onSaved={refresh} />}
        {tab === 'services' && (
          <ShopServicesEditor
            shopId={shop.id}
            shopType={shop.shopType}
            services={shop.services}
            onChanged={refresh}
          />
        )}
        {tab === 'media' && (
          <ShopMediaEditor
            shopId={shop.id}
            shopStatus={shop.status}
            photos={shop.photos}
            documents={docsQuery.data?.items ?? []}
            onChanged={refresh}
          />
        )}
      </div>
    </AppShell>
  );
}
