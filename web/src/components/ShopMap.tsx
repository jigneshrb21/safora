import { useEffect, useRef } from 'react';
import L from 'leaflet';
import { useNavigate } from 'react-router-dom';
import type { ShopSummary } from '../lib/types';
import { formatPaise, formatWaitRange, openStateMeta } from '../lib/format';

function createPinIcon(active: boolean) {
  const fill = active ? '#1565D8' : '#536B7F';
  return L.divIcon({
    className: 'safora-map-pin',
    html: `<span style="display:flex;align-items:center;justify-content:center;width:30px;height:30px;border-radius:9999px;background:${fill};border:3px solid #FFFFFF;box-shadow:0 6px 16px rgba(20,50,74,0.28);"><span style="width:8px;height:8px;border-radius:9999px;background:#22B8CF;"></span></span>`,
    iconSize: [30, 30],
    iconAnchor: [15, 15],
    popupAnchor: [0, -14],
  });
}

function escapeHtml(text: string): string {
  return text
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

export function ShopMap({
  shops,
  userLocation,
}: {
  shops: ShopSummary[];
  userLocation: { lat: number; lng: number } | null;
}) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<L.Map | null>(null);
  const markersRef = useRef<L.LayerGroup | null>(null);
  const navigate = useNavigate();

  useEffect(() => {
    const el = containerRef.current;
    if (!el || mapRef.current) {
      return;
    }

    const defaultCenter: [number, number] = userLocation
      ? [userLocation.lat, userLocation.lng]
      : [20.5937, 78.9629];
    const map = L.map(el, {
      center: defaultCenter,
      zoom: userLocation ? 13 : 5,
      scrollWheelZoom: false,
    });

    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noreferrer">OpenStreetMap</a> contributors',
    }).addTo(map);

    markersRef.current = L.layerGroup().addTo(map);
    mapRef.current = map;

    return () => {
      map.remove();
      mapRef.current = null;
      markersRef.current = null;
    };
  }, [userLocation]);

  useEffect(() => {
    const map = mapRef.current;
    const layer = markersRef.current;
    if (!map || !layer) {
      return;
    }

    layer.clearLayers();
    const boundsPoints: [number, number][] = [];

    if (userLocation) {
      const userMarker = L.circleMarker([userLocation.lat, userLocation.lng], {
        radius: 7,
        color: '#FFFFFF',
        weight: 2,
        fillColor: '#22B8CF',
        fillOpacity: 1,
      }).bindTooltip('Your location');
      userMarker.addTo(layer);
      boundsPoints.push([userLocation.lat, userLocation.lng]);
    }

    for (const shop of shops) {
      const isOnline = shop.openState === 'OPEN' && shop.onlineBookingEnabled;
      const meta = openStateMeta(shop.openState);
      const priceText =
        shop.startingPricePaise !== null ? `${formatPaise(shop.startingPricePaise)}+` : 'See rates';
      const waitText = formatWaitRange(shop.waitRangeMin);

      const popupEl = document.createElement('div');
      popupEl.style.minWidth = '180px';
      popupEl.innerHTML = `
        <div style="font-family:Inter,system-ui,sans-serif;color:#14324A;">
          <p style="margin:0 0 2px;font-weight:700;font-size:14px;">${escapeHtml(shop.name)}</p>
          <p style="margin:0 0 6px;font-size:12px;color:#536B7F;">${escapeHtml(shop.city)} · ${escapeHtml(meta.label)}</p>
          <p style="margin:0 0 8px;font-size:12px;color:#14324A;">${escapeHtml(waitText)} · <b>${escapeHtml(priceText)}</b></p>
        </div>
      `;
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.textContent = 'View shop';
      btn.style.cssText =
        'width:100%;min-height:36px;border:0;border-radius:8px;background:#1565D8;color:#FFFFFF;font-weight:600;font-size:13px;cursor:pointer;';
      btn.onclick = () => navigate(`/app/shops/${shop.id}`);
      popupEl.appendChild(btn);

      const marker = L.marker([shop.latitude, shop.longitude], { icon: createPinIcon(isOnline) }).bindPopup(popupEl);
      marker.addTo(layer);
      boundsPoints.push([shop.latitude, shop.longitude]);
    }

    if (boundsPoints.length === 1) {
      map.setView(boundsPoints[0], 13);
    } else if (boundsPoints.length > 1) {
      map.fitBounds(L.latLngBounds(boundsPoints), { padding: [36, 36], maxZoom: 15 });
    }
  }, [shops, userLocation, navigate]);

  return (
    <div className="safora-card overflow-hidden p-0">
      <div
        ref={containerRef}
        data-testid="shops-map"
        className="h-[420px] w-full sm:h-[500px]"
        aria-label="Map of approved wash shops"
      />
    </div>
  );
}
