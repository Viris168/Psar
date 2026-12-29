import { AiMetricsPage } from '@/features/dashboard/AiMetricsPage'
import { ChatPage } from '@/features/chat/pages/ChatPage'
import { DocumentsPage } from '@/features/chat/pages/DocumentsPage'
import { PurchaseApprovalsPage } from "@/features/admin/pages/PurchaseApprovalsPage"
import { createBrowserRouter, Navigate, Outlet } from 'react-router-dom'
import { DashboardPage } from '@/features/dashboard/DashboardPage'
import { DASHBOARD_ROLES } from '@/lib/auth'
import { AdminLayout } from '@/components/layout/AdminLayout'
import { StorefrontLayout } from '@/components/layout/StorefrontLayout'
import { NotFoundPage } from '@/components/NotFoundPage'
import { GuestOnly, RequireRole } from '@/components/RequireRole'
import { AdminOrderDetailPage } from '@/features/admin/pages/AdminOrderDetailPage'
import { AdminOrdersPage } from '@/features/admin/pages/AdminOrdersPage'
import { LoginPage } from '@/features/auth/pages/LoginPage'
import { RegisterPage } from '@/features/auth/pages/RegisterPage'
import { CartPage } from '@/features/cart/pages/CartPage'
import { HomePage } from '@/features/catalog/pages/HomePage'
import { ProductPage } from '@/features/catalog/pages/ProductPage'
import { CheckoutPage } from '@/features/checkout/pages/CheckoutPage'
import { OrderPaymentPage } from '@/features/checkout/pages/OrderPaymentPage'
import { PointsPage } from '@/features/loyalty/pages/PointsPage'
import { FavoritesPage } from '@/features/favorites/pages/FavoritesPage'
import { RewardsPage } from '@/features/loyalty/pages/RewardsPage'
import { VouchersPage } from '@/features/loyalty/pages/VouchersPage'
import { NotificationsPage } from '@/features/notifications/pages/NotificationsPage'
import { MyOrderDetailPage } from '@/features/orders/pages/MyOrderDetailPage'
import { MyOrdersPage } from '@/features/orders/pages/MyOrdersPage'
import { AccountLayout } from '@/features/profile/components/AccountLayout'
import { AccountHomePage } from '@/features/profile/pages/AccountHomePage'
import { AddressesPage } from '@/features/profile/pages/AddressesPage'
import { ProfilePage } from '@/features/profile/pages/ProfilePage'
import { MembershipPage } from '@/features/subscription/pages/MembershipPage'

/**
 * Every route of the storefront phase (task/task-storefront.md "Who sees what"). Guards are UI convenience;
 * the backend checks roles and ownership on every request.
 */
export const router = createBrowserRouter([
  {
    path: '/',
    element: <StorefrontLayout />,
    children: [
      // everyone
      { index: true, element: <HomePage /> },
      { path: 'products/:slug', element: <ProductPage /> },
      // logged out
      { path: 'login', element: <GuestOnly><LoginPage /></GuestOnly> },
      { path: 'register', element: <GuestOnly><RegisterPage /></GuestOnly> },
      // customers
      {
        element: (
          <RequireRole roles={['CUSTOMER']}>
            <Outlet />
          </RequireRole>
        ),
        children: [
          { path: 'chat', element: <ChatPage /> },
          { path: 'cart', element: <CartPage /> },
          { path: 'checkout', element: <CheckoutPage /> },
          { path: 'orders/:publicId/pay', element: <OrderPaymentPage /> },
          {
            path: 'account',
            element: <AccountLayout />,
            children: [
              { index: true, element: <AccountHomePage /> },
              { path: 'orders', element: <MyOrdersPage /> },
              { path: 'orders/:publicId', element: <MyOrderDetailPage /> },
              { path: 'favorites', element: <FavoritesPage /> },
              { path: 'notifications', element: <NotificationsPage /> },
              { path: 'profile', element: <ProfilePage /> },
              { path: 'addresses', element: <AddressesPage /> },
              { path: 'points', element: <PointsPage /> },
              { path: 'rewards', element: <RewardsPage /> },
              { path: 'vouchers', element: <VouchersPage /> },
              { path: 'membership', element: <MembershipPage /> },
            ],
          },
        ],
      },
    ],
  },
  {
    path: '/admin',
    element: (
      <RequireRole roles={['ADMIN', 'MANAGER', 'STAFF']}>
        <AdminLayout />
      </RequireRole>
    ),
    children: [
      { index: true, element: <Navigate to="/admin/orders" replace /> },
      { path: 'chat', element: <ChatPage /> },
      { path: 'ai-metrics', element: <RequireRole roles={['ADMIN']}><AiMetricsPage /></RequireRole> },
      { path: 'documents', element: <RequireRole roles={['ADMIN']}><DocumentsPage /></RequireRole> },
      { path: 'dashboard', element: <RequireRole roles={DASHBOARD_ROLES}><DashboardPage /></RequireRole> },
      { path: 'purchase-approvals', element: <RequireRole roles={DASHBOARD_ROLES}><PurchaseApprovalsPage /></RequireRole> },
      { path: 'orders', element: <AdminOrdersPage /> },
      { path: 'orders/:publicId', element: <AdminOrderDetailPage /> },
    ],
  },
  { path: '*', element: <NotFoundPage /> },
])
