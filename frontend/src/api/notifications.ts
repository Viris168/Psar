import { api } from '@/api/client'
import type { AppNotification } from '@/types/account'
import type { PageResponse } from '@/types/api'

// Step 0 adds fetchUnreadCount for the header bell; Agent B adds the rest of the notifications API here.

export async function fetchUnreadCount(): Promise<number> {
  const { data } = await api.get<{ count: number }>('/notifications/unread-count')
  return data.count
}

// ---- Agent B ---------------------------------------------------------------------------------------

export interface NotificationsQuery {
  unread?: boolean
  page?: number
  size?: number
}

/** My notifications, newest first. */
export async function fetchNotifications(query: NotificationsQuery = {}): Promise<PageResponse<AppNotification>> {
  const { data } = await api.get<PageResponse<AppNotification>>('/notifications', {
    params: { unread: query.unread || undefined, page: query.page ?? 0, size: query.size ?? 20 },
  })
  return data
}

export async function markNotificationRead(publicId: string): Promise<AppNotification> {
  const { data } = await api.patch<AppNotification>(`/notifications/${publicId}/read`)
  return data
}

/** Returns how many changed. */
export async function markAllNotificationsRead(): Promise<number> {
  const { data } = await api.post<{ updated: number }>('/notifications/read-all')
  return data.updated
}
