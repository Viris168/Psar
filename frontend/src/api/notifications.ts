import { api } from '@/api/client'

// Step 0 adds fetchUnreadCount for the header bell; Agent B adds the rest of the notifications API here.

export async function fetchUnreadCount(): Promise<number> {
  const { data } = await api.get<{ count: number }>('/notifications/unread-count')
  return data.count
}
