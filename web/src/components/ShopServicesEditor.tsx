import { useState } from 'react';
import { ApiError } from '../lib/apiClient';
import {
  allowedVehiclesForShopType,
  formatPaise,
  paiseToRupeesInput,
  rupeesInputToPaise,
  SERVICE_TYPE_LABELS,
  VEHICLE_LABELS,
} from '../lib/format';
import { createService, deactivateService, updateService } from '../lib/partnerApi';
import { hasMandatoryRates, requiredMandatoryTypes } from '../lib/partnerHelpers';
import type {
  ServicePriceInput,
  ServiceType,
  ShopServiceItem,
  ShopType,
  VehicleType,
} from '../lib/types';
import { Alert, Button, Card, Input, StatusBadge } from './ui';

function defaultVehiclesForService(serviceType: ServiceType, shopType: ShopType): VehicleType[] {
  if (serviceType === 'BIKE_WASH') return ['BIKE'];
  if (serviceType === 'CAR_NORMAL' || serviceType === 'CAR_PREMIUM') {
    return ['HATCHBACK', 'SEDAN', 'SUV'];
  }
  return allowedVehiclesForShopType(shopType);
}

interface PriceDraft {
  enabled: boolean;
  rupees: string;
  durationMin: string;
}

type PriceDraftMap = Partial<Record<VehicleType, PriceDraft>>;

function buildInitialDrafts(
  serviceType: ServiceType,
  shopType: ShopType,
  existing?: ShopServiceItem,
): PriceDraftMap {
  const allowed = defaultVehiclesForService(serviceType, shopType);
  const map: PriceDraftMap = {};
  for (const v of allowed) {
    const found = existing?.prices.find((p) => p.vehicleType === v);
    map[v] = {
      enabled: existing ? Boolean(found) : true,
      rupees: found ? paiseToRupeesInput(found.pricePaise) : '',
      durationMin: found ? String(found.durationMin) : v === 'BIKE' ? '15' : v === 'SUV' ? '40' : '30',
    };
  }
  return map;
}

function ServiceFormCard({
  shopId,
  shopType,
  serviceType,
  existing,
  onSaved,
  onCancel,
}: {
  shopId: string;
  shopType: ShopType;
  serviceType: ServiceType;
  existing?: ShopServiceItem;
  onSaved: () => void;
  onCancel: () => void;
}) {
  const vehicles = defaultVehiclesForService(serviceType, shopType);
  const isMandatory = serviceType !== 'CUSTOM';
  const [name, setName] = useState(
    existing?.name ??
      (serviceType === 'CUSTOM' ? '' : SERVICE_TYPE_LABELS[serviceType]),
  );
  const [description, setDescription] = useState(existing?.description ?? '');
  const [drafts, setDrafts] = useState<PriceDraftMap>(() =>
    buildInitialDrafts(serviceType, shopType, existing),
  );
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  function updateDraft(v: VehicleType, patch: Partial<PriceDraft>) {
    setDrafts((prev) => ({
      ...prev,
      [v]: {
        enabled: prev[v]?.enabled ?? true,
        rupees: prev[v]?.rupees ?? '',
        durationMin: prev[v]?.durationMin ?? '30',
        ...patch,
      },
    }));
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    const trimmedName = name.trim();
    if (!trimmedName) {
      setError('Enter a service name.');
      return;
    }

    const prices: ServicePriceInput[] = [];
    for (const v of vehicles) {
      const d = drafts[v];
      const include = isMandatory ? true : Boolean(d?.enabled);
      if (!include) continue;
      const paise = rupeesInputToPaise(d?.rupees ?? '');
      const duration = Number(d?.durationMin ?? '');
      if (paise === null || paise < 0) {
        setError(`Enter a valid GST-inclusive price in rupees for ${VEHICLE_LABELS[v]}.`);
        return;
      }
      if (!Number.isInteger(duration) || duration < 1 || duration > 480) {
        setError(`Enter a valid duration in minutes (1–480) for ${VEHICLE_LABELS[v]}.`);
        return;
      }
      prices.push({ vehicleType: v, pricePaise: paise, durationMin: duration });
    }

    if (prices.length === 0) {
      setError('Select at least one vehicle type and enter its price and duration.');
      return;
    }

    setSaving(true);
    try {
      if (existing) {
        await updateService(shopId, existing.id, {
          name: trimmedName,
          description: description.trim() || null,
          active: existing.active,
          prices,
        });
      } else {
        await createService(shopId, {
          name: trimmedName,
          type: serviceType,
          description: description.trim() || null,
          prices,
        });
      }
      onSaved();
    } catch (err) {
      setError(
        err instanceof ApiError
          ? err.message
          : 'Could not save service. Please try again.',
      );
    } finally {
      setSaving(false);
    }
  }

  return (
    <form onSubmit={handleSubmit} className="space-y-4 rounded-[16px] border border-[var(--blue)]/30 bg-[var(--sky-soft)]/50 p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-base font-bold text-[var(--ink)]">
          {existing ? `Edit ${existing.name}` : `Add ${SERVICE_TYPE_LABELS[serviceType]}`}
        </h3>
        <StatusBadge tone={isMandatory ? 'blue' : 'aqua'} label={isMandatory ? 'Required rate' : 'Custom service'} />
      </div>

      {error && <Alert tone="error">{error}</Alert>}

      <div className="grid gap-3 sm:grid-cols-2">
        <Input
          label="Service name"
          value={name}
          onChange={(e) => setName(e.target.value)}
          placeholder="e.g. Normal Wash"
          required
          disabled={saving}
        />
        <Input
          label="Short description (optional)"
          value={description}
          onChange={(e) => setDescription(e.target.value)}
          placeholder="e.g. Exterior foam wash and dry"
          disabled={saving}
        />
      </div>

      <div className="space-y-2.5">
        <p className="text-xs font-semibold uppercase tracking-wide text-[var(--mut)]">
          Prices (INR, GST inclusive) &amp; duration (minutes)
        </p>
        {vehicles.map((v) => {
          const d = drafts[v] ?? { enabled: true, rupees: '', durationMin: '30' };
          return (
            <div
              key={v}
              className="grid grid-cols-1 gap-2 rounded-[12px] border border-[var(--line)] bg-white p-3 sm:grid-cols-[130px_1fr_1fr] sm:items-end"
            >
              <div className="flex min-h-[44px] items-center gap-2">
                {!isMandatory && (
                  <input
                    type="checkbox"
                    aria-label={`Include ${VEHICLE_LABELS[v]}`}
                    checked={d.enabled}
                    disabled={saving}
                    onChange={(e) => updateDraft(v, { enabled: e.target.checked })}
                    className="h-4 w-4 accent-[var(--blue)]"
                  />
                )}
                <span className="text-sm font-bold text-[var(--ink)]">{VEHICLE_LABELS[v]}</span>
              </div>
              <Input
                label={`${VEHICLE_LABELS[v]} price (₹)`}
                type="number"
                inputMode="decimal"
                min="0"
                step="1"
                value={d.rupees}
                disabled={saving || (!isMandatory && !d.enabled)}
                onChange={(e) => updateDraft(v, { rupees: e.target.value })}
                placeholder="250"
              />
              <Input
                label={`${VEHICLE_LABELS[v]} time (min)`}
                type="number"
                inputMode="numeric"
                min="1"
                max="480"
                step="1"
                value={d.durationMin}
                disabled={saving || (!isMandatory && !d.enabled)}
                onChange={(e) => updateDraft(v, { durationMin: e.target.value })}
                placeholder="25"
              />
            </div>
          );
        })}
      </div>

      <div className="flex flex-wrap justify-end gap-2">
        <Button type="button" variant="secondary" disabled={saving} onClick={onCancel}>
          Cancel
        </Button>
        <Button type="submit" isLoading={saving}>
          {existing ? 'Save service' : 'Add service'}
        </Button>
      </div>
    </form>
  );
}

export function ShopServicesEditor({
  shopId,
  shopType,
  services,
  onChanged,
}: {
  shopId: string;
  shopType: ShopType;
  services: ShopServiceItem[];
  onChanged: () => void;
}) {
  const [editing, setEditing] = useState<{ mode: 'create'; type: ServiceType } | { mode: 'edit'; service: ShopServiceItem } | null>(null);
  const [actionId, setActionId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const required = requiredMandatoryTypes(shopType);
  const complete = hasMandatoryRates(services, shopType);

  async function handleToggleActive(svc: ShopServiceItem) {
    setError(null);
    setActionId(svc.id);
    try {
      if (svc.active) {
        await deactivateService(shopId, svc.id);
      } else {
        await updateService(shopId, svc.id, {
          name: svc.name,
          description: svc.description,
          active: true,
          prices: svc.prices.map((p) => ({
            vehicleType: p.vehicleType,
            pricePaise: p.pricePaise,
            durationMin: p.durationMin,
          })),
        });
      }
      onChanged();
    } catch (err) {
      setError(
        err instanceof ApiError
          ? err.message
          : 'Could not update service status. Please try again.',
      );
    } finally {
      setActionId(null);
    }
  }

  return (
    <div className="space-y-4">
      {!complete ? (
        <Alert tone="warning" title="Mandatory rates incomplete">
          Add active rates for:{' '}
          <strong>{required.map((t) => SERVICE_TYPE_LABELS[t]).join(', ')}</strong>.
          {shopType !== 'BIKE' && ' Car services require Hatchback, Sedan, and SUV prices.'}
        </Alert>
      ) : (
        <Alert tone="success" title="Mandatory rates complete">
          All required prices for your shop type are active. You can also add custom services below.
        </Alert>
      )}

      {error && <Alert tone="error">{error}</Alert>}

      {/* Quick-add buttons for missing mandatory types */}
      <div className="flex flex-wrap gap-2">
        {required.map((type) => {
          const alreadyActive = services.some((s) => s.active && s.type === type);
          if (alreadyActive) return null;
          return (
            <Button
              key={type}
              type="button"
              onClick={() => setEditing({ mode: 'create', type })}
            >
              + Add {SERVICE_TYPE_LABELS[type]}
            </Button>
          );
        })}
        <Button
          type="button"
          variant="secondary"
          onClick={() => setEditing({ mode: 'create', type: 'CUSTOM' })}
        >
          + Add custom service
        </Button>
      </div>

      {editing && (
        <ServiceFormCard
          shopId={shopId}
          shopType={shopType}
          serviceType={editing.mode === 'create' ? editing.type : editing.service.type}
          existing={editing.mode === 'edit' ? editing.service : undefined}
          onSaved={() => {
            setEditing(null);
            onChanged();
          }}
          onCancel={() => setEditing(null)}
        />
      )}

      {services.length === 0 ? (
        <Card className="text-center text-sm text-[var(--mut)]">
          No services added yet. Use the buttons above to add your mandatory rates.
        </Card>
      ) : (
        <div className="space-y-3">
          {services.map((svc) => (
            <Card key={svc.id} className={`space-y-3 ${svc.active ? '' : 'opacity-70'}`}>
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div className="space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <h3 className="text-base font-bold text-[var(--ink)]">{svc.name}</h3>
                    <StatusBadge
                      tone={svc.type === 'CUSTOM' ? 'aqua' : 'blue'}
                      label={SERVICE_TYPE_LABELS[svc.type]}
                    />
                    {!svc.active && <StatusBadge tone="neutral" label="Inactive" />}
                  </div>
                  {svc.description && <p className="text-xs text-[var(--mut)]">{svc.description}</p>}
                </div>
                <div className="flex flex-wrap gap-2">
                  <Button
                    type="button"
                    variant="secondary"
                    className="!px-3.5 !text-xs"
                    disabled={actionId === svc.id}
                    onClick={() => setEditing({ mode: 'edit', service: svc })}
                  >
                    Edit
                  </Button>
                  <Button
                    type="button"
                    variant={svc.active ? 'danger' : 'secondary'}
                    className="!px-3.5 !text-xs"
                    isLoading={actionId === svc.id}
                    onClick={() => handleToggleActive(svc)}
                  >
                    {svc.active ? 'Deactivate' : 'Reactivate'}
                  </Button>
                </div>
              </div>

              <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
                {svc.prices.map((p) => (
                  <div key={p.id} className="rounded-[10px] border border-[var(--line)] bg-[var(--bg)] px-3 py-2">
                    <p className="text-xs font-medium text-[var(--mut)]">{VEHICLE_LABELS[p.vehicleType]}</p>
                    <p className="text-sm font-bold text-[var(--ink)] tabular-nums">{formatPaise(p.pricePaise)}</p>
                    <p className="text-xs text-[var(--mut)] tabular-nums">{p.durationMin} min</p>
                  </div>
                ))}
              </div>
            </Card>
          ))}
        </div>
      )}
    </div>
  );
}
