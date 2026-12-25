import { test, expect } from '@playwright/test'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const PORTALS = [
  { role: 'ADMIN', home: '/admin/users', link: 'Orders', target: /\/admin\/orders$/ },
  { role: 'SELLER', home: '/seller/dashboard', link: 'Inventory', target: /\/seller\/inventory$/ },
]

const sidewaysOverflow = (page) =>
  page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)

for (const { role, home, link, target } of PORTALS) {
  test.describe(`${role} portal menu`, () => {
    test.beforeEach(async ({ page }) => {
      await installIsolatedApiMocks(page)
      await seedAuthSession(page, role)
    })

    test('is a closed drawer on a phone and opens on demand', async ({ page }) => {
      await page.setViewportSize({ width: 375, height: 812 })
      await page.goto(home)
      const menu = page.getByRole('complementary', { name: 'Sidebar navigation' })
      const open = page.getByRole('button', { name: 'Expand sidebar' })

      await expect(open).toBeVisible()
      await expect(menu).toHaveCount(0)
      expect(await sidewaysOverflow(page)).toBeLessThanOrEqual(0)

      await open.click()
      await expect(menu).toBeVisible()
      await page.keyboard.press('Escape')
      await expect(menu).toHaveCount(0)

      await open.click()
      await menu.getByRole('link', { name: link, exact: true }).click()
      await expect(page).toHaveURL(target)
      await expect(menu).toHaveCount(0)
      expect(await sidewaysOverflow(page)).toBeLessThanOrEqual(0)
    })

    test('still collapses beside the page on a desktop and is remembered', async ({ page }) => {
      await page.setViewportSize({ width: 1280, height: 800 })
      await page.goto(home)
      const menu = page.getByRole('complementary', { name: 'Sidebar navigation' })
      await expect(menu).toBeVisible()
      await page.getByRole('button', { name: 'Collapse sidebar' }).click()
      await expect(menu).toHaveClass(/is-collapsed/)
      await page.reload()
      await expect(menu).toHaveClass(/is-collapsed/)
    })
  })
}
