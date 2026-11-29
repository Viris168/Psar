import 'leaflet/dist/leaflet.css'
import L from 'leaflet'
import markerIcon2x from 'leaflet/dist/images/marker-icon-2x.png'
import markerIcon from 'leaflet/dist/images/marker-icon.png'
import markerShadow from 'leaflet/dist/images/marker-shadow.png'
import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { MapContainer, Marker, TileLayer, useMap, useMapEvents } from 'react-leaflet'
import { Button } from '@/components/ui'

export interface LatLng {
  lat: number
  lng: number
}

/** Central Phnom Penh (Wat Phnom area) */
const CENTER: LatLng = { lat: 11.5564, lng: 104.9282 }

const pinIcon = L.icon({
  iconUrl: markerIcon,
  iconRetinaUrl: markerIcon2x,
  shadowUrl: markerShadow,
  iconSize: [25, 41],
  iconAnchor: [12, 41],
  shadowSize: [41, 41],
})

/** 6 decimals ≈ 10 cm: plenty for a delivery pin. */
const round = (value: number) => Math.round(value * 1e6) / 1e6

function ClickToPin({ onChange }: { onChange: (value: LatLng) => void }) {
  useMapEvents({ click: (event) => onChange({ lat: round(event.latlng.lat), lng: round(event.latlng.lng) }) })
  return null
}

/** Moves the map when the pin is set from outside (e.g. "use my location"). */
function FollowPin({ value }: { value: LatLng | null }) {
  const map = useMap()
  useEffect(() => {
    if (value && !map.getBounds().pad(-0.1).contains(value)) map.setView(value, Math.max(map.getZoom(), 16))
  }, [map, value])
  return null
}

interface Props {
  value: LatLng | null
  onChange: (value: LatLng) => void
}

/** OpenStreetMap with a draggable pin: tap the map or drag the pin; "use my location" asks the browser. */
export function AddressMap({ value, onChange }: Props) {
  const { t } = useTranslation()
  const [locating, setLocating] = useState(false)
  const [geoError, setGeoError] = useState<string | null>(null)

  const handlers = useMemo<L.LeafletEventHandlerFnMap>(
    () => ({
      dragend: (event) => {
        const position = (event.target as L.Marker).getLatLng()
        onChange({ lat: round(position.lat), lng: round(position.lng) })
      },
    }),
    [onChange],
  )

  const locate = () => {
    if (!('geolocation' in navigator)) {
      setGeoError(t('shop.address.geoUnsupported'))
      return
    }
    setLocating(true)
    setGeoError(null)
    navigator.geolocation.getCurrentPosition(
      (position) => {
        setLocating(false)
        onChange({ lat: round(position.coords.latitude), lng: round(position.coords.longitude) })
      },
      () => {
        setLocating(false)
        setGeoError(t('shop.address.geoFailed'))
      },
      { enableHighAccuracy: true, timeout: 10_000 },
    )
  }

  return (
    <div className="space-y-2">
      {/* isolate: Leaflet panes use z-index 400+, keep them under the sticky header */}
      <div className="isolate h-64 overflow-hidden rounded-lg border border-gray-300 sm:h-80">
        <MapContainer center={value ?? CENTER} zoom={value ? 16 : 13} scrollWheelZoom={false} className="h-full w-full">
          <TileLayer attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors' url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png" />
          <ClickToPin onChange={onChange} />
          <FollowPin value={value} />
          {value && <Marker position={value} draggable icon={pinIcon} eventHandlers={handlers} />}
        </MapContainer>
      </div>
      <div className="flex flex-wrap items-center gap-3">
        <Button variant="secondary" size="sm" onClick={locate} loading={locating}>
          {t('shop.address.useMyLocation')}
        </Button>
        <span className="text-xs text-gray-500">
          {value ? t('shop.address.pinAt', { lat: value.lat.toFixed(5), lng: value.lng.toFixed(5) }) : t('shop.address.tapMap')}
        </span>
      </div>
      {geoError && (
        <p role="alert" className="text-sm text-red-600">
          {geoError}
        </p>
      )}
    </div>
  )
}

export default AddressMap
