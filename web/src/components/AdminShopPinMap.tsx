import { useEffect, useRef } from 'react';
import L from 'leaflet';

export function AdminShopPinMap({
  name,
  latitude,
  longitude,
}: {
  name: string;
  latitude: number;
  longitude: number;
}) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<L.Map | null>(null);

  useEffect(() => {
    const el = containerRef.current;
    if (!el || mapRef.current) return;

    const map = L.map(el, {
      center: [latitude, longitude],
      zoom: 15,
      scrollWheelZoom: false,
    });

    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noreferrer">OpenStreetMap</a> contributors',
    }).addTo(map);

    const icon = L.divIcon({
      className: 'safora-map-pin',
      html: `<div style="width:26px;height:26px;border-radius:9999px;background:#1565D8;border:3px solid #fff;box-shadow:0 3px 10px rgba(20,50,74,.35);"></div>`,
      iconSize: [26, 26],
      iconAnchor: [13, 13],
    });

    L.marker([latitude, longitude], { icon }).addTo(map);
    mapRef.current = map;

    return () => {
      map.remove();
      mapRef.current = null;
    };
  }, [latitude, longitude]);

  return (
    <div className="overflow-hidden rounded-[14px] border border-[var(--line)] bg-[var(--sky-soft)]">
      <div
        ref={containerRef}
        className="h-[220px] w-full sm:h-[260px]"
        aria-label={`Map location for ${name}`}
      />
    </div>
  );
}
