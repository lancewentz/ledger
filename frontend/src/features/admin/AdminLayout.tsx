import { Outlet } from 'react-router'

import { Tab, TabBar } from '../../components/Tabs'

/** `/admin/...` (system admins only, see RequireSystemAdmin): the same tab bar as a business's pages. */
export function AdminLayout() {
  return (
    <>
      <TabBar label="System admin">
        <Tab to="/admin/businesses" span="col-span-6">
          Businesses
        </Tab>
        <Tab to="/admin/users" span="col-span-6">
          Users
        </Tab>
      </TabBar>
      <Outlet />
    </>
  )
}
