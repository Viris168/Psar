import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { RouterProvider } from 'react-router-dom'
import { isAxiosError } from 'axios'
import { router } from '@/app/router'
import { ToastProvider } from '@/components/ui/Toast'
import { startSession } from '@/hooks/useAuth'
import '@/i18n'
import './index.css'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      refetchOnWindowFocus: false,
      // Retry network blips once; a 4xx answer won't change by asking again.
      retry: (failureCount, error) => failureCount < 1 && !(isAxiosError(error) && (error.response?.status ?? 500) < 500),
    },
  },
})

void startSession()

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <RouterProvider router={router} />
      </ToastProvider>
    </QueryClientProvider>
  </StrictMode>,
)
