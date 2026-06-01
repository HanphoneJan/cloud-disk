import { useEffect } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { RouterProvider, createRouter, createRootRoute, createRoute, Outlet, redirect } from '@tanstack/react-router'
import { Toaster } from 'sonner'
import { setOnUnauthorized } from '@/api/client'
import '@/i18n'
import AppLayout from '@/components/AppLayout'
import LoginPage from '@/pages/LoginPage'
import MyFilesPage from '@/pages/MyFilesPage'
import FileBrowserPage from '@/pages/FileBrowserPage'
import ShareListPage from '@/pages/ShareListPage'
import RecycleBinPage from '@/pages/RecycleBinPage'
import ShareAccessPage from '@/pages/ShareAccessPage'
import NotFoundPage from '@/pages/NotFoundPage'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      retry: 1,
    },
  },
})

// Route definitions
const rootRoute = createRootRoute({
  component: () => <Outlet />,
})

const loginRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: '/login',
  component: LoginPage,
})

const appLayoutRoute = createRoute({
  getParentRoute: () => rootRoute,
  id: 'app',
  component: AppLayout,
  beforeLoad: () => {
    if (!localStorage.getItem('auth-token')) {
      throw redirect({ to: '/login' })
    }
  },
})

const myFilesRoute = createRoute({
  getParentRoute: () => appLayoutRoute,
  path: '/',
  component: MyFilesPage,
})

const browseBucketRoute = createRoute({
  getParentRoute: () => appLayoutRoute,
  path: '/browse/$bucket',
  component: FileBrowserPage,
})

const oldBucketsRedirectRoute = createRoute({
  getParentRoute: () => appLayoutRoute,
  path: '/buckets',
  beforeLoad: () => {
    throw redirect({ to: '/' })
  },
})

const sharesRoute = createRoute({
  getParentRoute: () => appLayoutRoute,
  path: '/shares',
  component: ShareListPage,
})

const recycleRoute = createRoute({
  getParentRoute: () => appLayoutRoute,
  path: '/recycle',
  component: RecycleBinPage,
})

const shareAccessRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: '/s/$token',
  component: ShareAccessPage,
})

const notFoundRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: '*',
  component: NotFoundPage,
})

const routeTree = rootRoute.addChildren([
  loginRoute,
  appLayoutRoute.addChildren([
    myFilesRoute,
    browseBucketRoute,
    oldBucketsRedirectRoute,
    sharesRoute,
    recycleRoute,
  ]),
  shareAccessRoute,
  notFoundRoute,
])

const router = createRouter({
  routeTree,
  context: { queryClient },
  defaultPreload: 'intent',
})

declare module '@tanstack/react-router' {
  interface Register {
    router: typeof router
  }
}

export default function App() {
  useEffect(() => {
    setOnUnauthorized(() => {
      router.navigate({ to: '/login' })
    })
  }, [])

  return (
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
      <Toaster richColors />
    </QueryClientProvider>
  )
}
