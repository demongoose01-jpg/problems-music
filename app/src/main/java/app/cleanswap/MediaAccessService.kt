package app.cleanswap

import android.service.notification.NotificationListenerService

/**
 * Пустой сервис. Нужен только для того, чтобы Android разрешил читать
 * активные медиасессии (что сейчас играет). Уведомления не читаются.
 */
class MediaAccessService : NotificationListenerService()
