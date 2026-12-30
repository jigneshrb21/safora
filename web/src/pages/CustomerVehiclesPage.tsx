import { useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { AppShell } from '../components/AppShell';
import { Alert, Button, Card, Input, Spinner, StatusBadge } from '../components/ui';
import { createVehicle, deleteVehicle, listVehicles, updateVehicle } from '../lib/customerApi';
import { ApiError } from '../lib/apiClient';
import { VEHICLE_LABELS } from '../lib/format';
import type { Vehicle, VehicleType } from '../lib/types';

const VEHICLE_TYPES: VehicleType[] = ['BIKE', 'HATCHBACK', 'SEDAN', 'SUV'];

export function CustomerVehiclesPage() {
  const queryClient = useQueryClient();
  const [editing, setEditing] = useState<Vehicle | null>(null);
  const [vehicleType, setVehicleType] = useState<VehicleType>('HATCHBACK');
  const [number, setNumber] = useState('');
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [deletingId, setDeletingId] = useState<string | null>(null);

  const vehiclesQuery = useQuery({
    queryKey: ['vehicles'],
    queryFn: listVehicles,
    retry: false,
  });

  const saveMutation = useMutation({
    mutationFn: (payload: { id?: string; vehicleType: VehicleType; number: string }) =>
      payload.id
        ? updateVehicle(payload.id, { vehicleType: payload.vehicleType, number: payload.number })
        : createVehicle({ vehicleType: payload.vehicleType, number: payload.number }),
    onSuccess: () => {
      setErrorMessage(null);
      setEditing(null);
      setNumber('');
      void queryClient.invalidateQueries({ queryKey: ['vehicles'] });
    },
    onError: (err) => {
      setErrorMessage(err instanceof ApiError ? err.message : 'Could not save vehicle.');
    },
  });

  const deleteMutation = useMutation({
    mutationFn: deleteVehicle,
    onMutate: (id) => setDeletingId(id),
    onSuccess: () => {
      setErrorMessage(null);
      void queryClient.invalidateQueries({ queryKey: ['vehicles'] });
    },
    onError: (err) => {
      setErrorMessage(err instanceof ApiError ? err.message : 'Could not delete vehicle.');
    },
    onSettled: () => setDeletingId(null),
  });

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (saveMutation.isPending) return;
    const normalized = number.trim().toUpperCase();
    if (!normalized) {
      setErrorMessage('Enter a vehicle number.');
      return;
    }
    saveMutation.mutate({ id: editing?.id, vehicleType, number: normalized });
  }

  function startEdit(v: Vehicle) {
    setEditing(v);
    setVehicleType(v.vehicleType);
    setNumber(v.number);
    setErrorMessage(null);
  }

  const vehicles = vehiclesQuery.data?.items ?? [];

  return (
    <AppShell
      title="Saved vehicles"
      description="Save your bike or car numbers for quicker booking."
    >
      <div className="grid gap-5 lg:grid-cols-5">
        <Card className="space-y-4 lg:col-span-2">
          <h2 className="text-lg font-bold text-[var(--ink)]">
            {editing ? 'Edit vehicle' : 'Add a vehicle'}
          </h2>
          {errorMessage && <Alert tone="error">{errorMessage}</Alert>}
          <form onSubmit={handleSubmit} noValidate className="space-y-4">
            <div className="space-y-1.5">
              <p className="text-sm font-semibold text-[var(--ink)]">Vehicle type</p>
              <div className="grid grid-cols-2 gap-2">
                {VEHICLE_TYPES.map((vt) => {
                  const active = vehicleType === vt;
                  return (
                    <button
                      key={vt}
                      type="button"
                      aria-pressed={active}
                      onClick={() => setVehicleType(vt)}
                      className={`min-h-[44px] rounded-[11px] border px-3 text-sm font-semibold transition-colors ${
                        active
                          ? 'border-[var(--blue)] bg-[var(--blue)] text-white'
                          : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                      }`}
                    >
                      {VEHICLE_LABELS[vt]}
                    </button>
                  );
                })}
              </div>
            </div>

            <Input
              label="Vehicle number"
              name="number"
              maxLength={20}
              placeholder="MH12AB1234"
              value={number}
              onChange={(e) => setNumber(e.target.value.toUpperCase())}
            />

            <div className="flex gap-2">
              <Button
                type="submit"
                className="flex-1"
                isLoading={saveMutation.isPending}
                disabled={saveMutation.isPending}
              >
                {saveMutation.isPending ? 'Saving…' : editing ? 'Save changes' : 'Add vehicle'}
              </Button>
              {editing && (
                <Button
                  variant="secondary"
                  onClick={() => {
                    setEditing(null);
                    setNumber('');
                    setErrorMessage(null);
                  }}
                >
                  Cancel
                </Button>
              )}
            </div>
          </form>
        </Card>

        <div className="space-y-3 lg:col-span-3">
          {vehiclesQuery.isLoading && (
            <Card className="flex flex-col items-center gap-3 py-10 text-center">
              <Spinner label="Loading vehicles" />
              <p className="text-sm text-[var(--mut)]">Loading saved vehicles…</p>
            </Card>
          )}

          {vehiclesQuery.isError && (
            <Card className="space-y-4">
              <Alert tone="error">
                {vehiclesQuery.error instanceof ApiError
                  ? vehiclesQuery.error.message
                  : 'Could not load vehicles.'}
              </Alert>
              <Button onClick={() => void vehiclesQuery.refetch()}>Try again</Button>
            </Card>
          )}

          {!vehiclesQuery.isLoading && !vehiclesQuery.isError && vehicles.length === 0 && (
            <Card className="space-y-2 py-10 text-center">
              <h2 className="text-lg font-bold text-[var(--ink)]">No saved vehicles</h2>
              <p className="text-sm text-[var(--mut)]">Add your first bike or car using the form.</p>
            </Card>
          )}

          {!vehiclesQuery.isLoading && !vehiclesQuery.isError && vehicles.length > 0 && (
            <div className="space-y-3">
              {vehicles.map((v) => (
                <Card key={v.id} className="flex flex-wrap items-center justify-between gap-3">
                  <div className="space-y-1">
                    <p className="font-heading text-lg font-extrabold text-[var(--ink)]">{v.number}</p>
                    <StatusBadge tone="aqua" label={VEHICLE_LABELS[v.vehicleType]} />
                  </div>
                  <div className="flex gap-2">
                    <Button variant="secondary" onClick={() => startEdit(v)}>
                      Edit
                    </Button>
                    <Button
                      variant="danger"
                      isLoading={deletingId === v.id}
                      disabled={deleteMutation.isPending}
                      onClick={() => deleteMutation.mutate(v.id)}
                    >
                      Delete
                    </Button>
                  </div>
                </Card>
              ))}
            </div>
          )}
        </div>
      </div>
    </AppShell>
  );
}
