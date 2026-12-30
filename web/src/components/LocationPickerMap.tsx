import { useEffect, useRef, useState } from 'react';
import L from 'leaflet';
import { Button } from './ui';

interface LocationPickerMapProps {
  latitude: number;
  longitude: number;
  onChange: (lat: number, lng: number) => void;
}

function pinIcon(): L.DivIcon {
  return L.divIcon({
    className: 'safora-map-pin',
    html: `<div style="width:28px;height:28px;border-radius:9999px;background:#1565D8;border:3px solid #fff;box-shadow:0 3px 10px rgba(20,50,74,.35);"></div>`,
    iconSize: [28, 28],
    iconAnchor: [14, 14],
  });
}

export function LocationPickerMap({ latitude, longitude, onChange }: LocationPickerMapProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<L.Map | null>(null);
  const markerRef = useRef<L.Marker | null>(null);
  const onChangeRef = useRef(onChange);
  const [geoError, setGeoError] = useState<string | null>(null);
  const [locating, setLocating] = useState(false);

  useEffect(() => {
    onChangeRef.current = onChange;
  }, [onChange]);

  useEffect(() => {
    const el = containerRef.current;
    if (!el || mapRef.current) return;

    const map = L.map(el, {
      scrollWheelZoom: false,
      zoomControl: true,
    }).setView([latitude, longitude], 14);

    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
      maxZoom: 19,
    }).addTo(map);

    const marker = L.marker([latitude, longitude], {
      icon: pinIcon(),
      draggable: true,
    }).addTo(map);

    marker.on('dragend', () => {
      const pos = marker.getLatLng();
      onChangeRef.current(Number(pos.lat.toFixed(6)), Number(pos.lng.toFixed(6)));
    });

    map.on('click', (e: L.LeafletMouseEvent) => {
      const lat = Number(e.latlng.lat.toFixed(6));
      const lng = Number(e.latlng.lng.toFixed(6));
      marker.setLatLng([lat, lng]);
      onChangeRef.current(lat, lng);
    });

    mapRef.current = map;
    markerRef.current = marker;

    return () => {
      map.remove();
      mapRef.current = null;
      markerRef.current = null;
    };
    // Initial mount only — updates synced in the effect below.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    const map = mapRef.current;
    const marker = markerRef.current;
    if (!map || !marker) return;
    const current = marker.getLatLng();
    if (Math.abs(current.lat - latitude) > 1e-6 || Math.abs(current.lng - longitude) > 1e-6) {
      marker.setLatLng([latitude, longitude]);
      map.setView([latitude, longitude], map.getZoom());
    }
  }, [latitude, longitude]);

  function handleUseMyLocation() {
    if (typeof navigator === 'undefined' || !navigator.geolocation) {
      setGeoError('Location is not available in this browser. Tap the map to place the pin.');
      return;
    }
    setGeoError(null);
    setLocating(true);
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        setLocating(false);
        const lat = Number(pos.coords.latitude.toFixed(6));
        const lng = Number(pos.coords.longitude.toFixed(6));
        onChange(lat, lng);
        mapRef.current?.setView([lat, lng], 16);
      },
      () => {
        setLocating(false);
        setGeoError('Could not read your location. Tap or drag the pin on the map instead.');
      },
      { enableHighAccuracy: true, timeout: 10000 },
    );
  }

  return (
    <div className="space-y-2.5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-xs font-medium text-[var(--mut)]">
          Tap the map or drag the blue pin to your shop entrance.
        </p>
        <Button type="button" variant="secondary" onClick={handleUseMyLocation} isLoading={locating} className="!px-3.5 !text-xs">
          Use my location
        </Button>
      </div>
      {geoError && (
        <p className="text-xs font-medium text-[var(--warn)]" role="status">
          {geoError}
        </p>
      )}
      <div className="overflow-hidden rounded-[16px] border border-[var(--line)] bg-[var(--sky-soft)]">
        <div
          ref={containerRef}
          className="h-[260px] w-full sm:h-[300px]"
          aria-label="Shop location map pin picker"
        />
      </div>
      <p className="text-xs text-[var(--mut)] tabular-nums">
        Selected pin: {latitude.toFixed(5)}, {longitude.toFixed(5)}
      </p>
    </div>
  );
}
