package com.uecpp.buildprogress;

import static com.uecpp.toolkit.ToolkitBundle.msg;

import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationGroup;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.project.Project;
import com.uecpp.buildprogress.core.BuildSnapshot;
import com.uecpp.buildprogress.core.Fmt;
import com.uecpp.buildprogress.core.UbtOutputParser.Phase;
import com.intellij.openapi.util.text.StringUtil;
import com.uecpp.buildprogress.settings.UEBuildSettings;
import org.jetbrains.annotations.NotNull;

/** One notification when an Unreal build finishes: the progress bar is gone by then, so the result must be stated. */
final class UEBuildNotifier {

    private UEBuildNotifier() {
    }

    static void notifyFinished(@NotNull Project project, @NotNull BuildSnapshot snapshot) {
        var settings = UEBuildSettings.getInstance().getState();
        boolean success = snapshot.phase == Phase.SUCCEEDED;
        if (!settings.notifyOnFinish || (success && settings.failuresOnly)
                || (!success && snapshot.phase != Phase.FAILED) || project.isDisposed()) {
            return;
        }
        NotificationGroup group = NotificationGroupManager.getInstance()
                .getNotificationGroup(UEBuildProgressService.NOTIFICATION_GROUP_ID);
        if (group == null) {
            return;
        }

        NotificationType type = success ? NotificationType.INFORMATION : NotificationType.ERROR;
        String title = success ? msg("notify.success") : msg("status.failed");
        Notification notification = group.createNotification(title, StringUtil.escapeXmlEntities(summary(snapshot, success)), type);
        notification.addAction(NotificationAction.createSimple(msg("notify.output"), () -> UEBuildUi.openBuildOutput(project)));
        notification.addAction(NotificationAction.createSimple(msg("notify.open"), () -> UEBuildUi.openToolWindow(project)));
        notification.notify(project);
    }

    private static String summary(@NotNull BuildSnapshot snapshot, boolean success) {
        StringBuilder text = new StringBuilder();
        if (!snapshot.subtitle.isEmpty()) {
            text.append(snapshot.subtitle);
        }
        if (snapshot.hasKnownTotal()) {
            append(text, msg("count.progress", snapshot.done, snapshot.total));
        } else if (snapshot.done > 0) {
            append(text, msg("count.actions", snapshot.done));
        }
        long elapsed = snapshot.elapsedMillis();
        if (elapsed > 0) {
            append(text, msg("build.elapsed", Fmt.duration(elapsed)));
        }
        if (snapshot.errorCount > 0) {
            append(text, msg("count.errors", snapshot.errorCount));
        }
        if (snapshot.warningCount > 0) {
            append(text, msg("count.warnings", snapshot.warningCount));
        }
        return text.length() == 0 ? (success ? msg("notify.finished") : msg("notify.check.log")) : text.toString();
    }

    private static void append(@NotNull StringBuilder text, String part) {
        if (text.length() > 0) {
            text.append("  ·  ");
        }
        text.append(part);
    }
}
