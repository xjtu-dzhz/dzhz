import { common } from '@kit.AbilityKit'
import { deviceInfo } from '@kit.BasicServicesKit'
import { formProvider } from '@kit.FormKit'

export function canOpenLauncherFormManager(): boolean {
  try {
    return deviceInfo.sdkApiVersion >= 18 && canIUse('SystemCapability.Ability.Form')
  } catch (_) {
    return false
  }
}

export function openLauncherFormManager(context: common.UIAbilityContext): boolean {
  if (!canOpenLauncherFormManager()) return false
  try {
    formProvider.openFormManager({
      bundleName: context.abilityInfo.bundleName,
      abilityName: 'EntryAbility',
      moduleName: 'entry',
    })
    return true
  } catch (_) {
    return false
  }
}
