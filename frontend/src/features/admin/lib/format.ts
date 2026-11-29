/** Date and time in the UI language (Phnom Penh time is the browser's; the API sends instants). */
export function formatDateTime(iso: string, language: string): string {
  return new Intl.DateTimeFormat(language === 'km' ? 'km-KH' : 'en-GB', {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(new Date(iso))
}

/** Google Maps at the order's pin (what drivers use). */
export function mapUrl(latitude: number, longitude: number): string {
  return `https://www.google.com/maps/search/?api=1&query=${latitude},${longitude}`
}

/** A yyyy-mm-dd date input as the start of that local day, ISO instant. */
export function startOfDay(date: string): string {
  return new Date(`${date}T00:00:00`).toISOString()
}

/** A yyyy-mm-dd date input as the start of the next local day (the API's `to` is exclusive). */
export function startOfNextDay(date: string): string {
  const day = new Date(`${date}T00:00:00`)
  day.setDate(day.getDate() + 1)
  return day.toISOString()
}
