import common from './common'
import layout from './layout'
import login from './login'
import settings from './settings'
import dashboard from './dashboard'
import ai from './ai'
import workorder from './workorder'
import quality from './quality'
import process from './process'
import bom from './bom'
import material from './material'
import alarm from './alarm'
import report from './report'
import device from './device'
import planning from './planning'
import basic from './basic'
import admin from './admin'
import formCheck from './formCheck'
import operations from './operations'
import apiToken from './apiToken'

const enUS: Record<string, string> = {
  ...common,
  ...layout,
  ...login,
  ...settings,
  ...dashboard,
  ...ai,
  ...workorder,
  ...quality,
  ...process,
  ...bom,
  ...material,
  ...alarm,
  ...report,
  ...device,
  ...planning,
  ...basic,
  ...admin,
  ...formCheck,
  ...operations,
  ...apiToken,
}

export default enUS
