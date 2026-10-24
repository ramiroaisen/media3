/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package androidx.media3.session;

import static androidx.media3.session.MediaNotificationManager.SELF_INTENT_UID_KEY;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.robolectric.Shadows.shadowOf;

import android.app.ForegroundServiceStartNotAllowedException;
import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;
import androidx.annotation.Nullable;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowService;

/**
 * RADIOTUNE PATCH 4: {@link MediaSessionService#stopSelfSafely} must not crash the process when
 * the system refuses its shutdown foreground promotion (Play group b5f6fccecedb8dfc).
 */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 31)
public class MediaSessionServiceFgsNotAllowedTest {

  @Test
  @Config(shadows = ShadowServiceRefusingForeground.class)
  public void staleStartIntent_foregroundStartNotAllowed_stopsWithoutCrashing() {
    ServiceController<TestService> serviceController = Robolectric.buildService(TestService.class);
    TestService service = serviceController.create().get();

    // The production stack: a start intent carrying another instance's uid reaches the
    // stale-intent branch of onStartCommand, which calls stopSelfSafely.
    service.onStartCommand(staleSelfIntent(), /* flags= */ 0, /* startId= */ 1);

    assertThat(shadowOf(service).isStoppedBySelf()).isTrue();
    serviceController.destroy();
  }

  @Test
  @Config(shadows = ShadowServiceRefusingForeground.class)
  public void mediaButtonWithoutSession_foregroundStartNotAllowed_stopsWithoutCrashing() {
    ServiceController<TestService> serviceController = Robolectric.buildService(TestService.class);
    TestService service = serviceController.create().get();

    // The other stopSelfSafely caller: a first media-button start the app provides no session for.
    Intent mediaButton =
        new Intent(context(), TestService.class)
            .setAction(Intent.ACTION_MEDIA_BUTTON)
            .putExtra(
                Intent.EXTRA_KEY_EVENT,
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY));
    service.onStartCommand(mediaButton, /* flags= */ 0, /* startId= */ 1);

    assertThat(shadowOf(service).isStoppedBySelf()).isTrue();
    serviceController.destroy();
  }

  @Test
  public void staleStartIntent_foregroundStartAllowed_promotesThenStops() {
    ServiceController<TestService> serviceController = Robolectric.buildService(TestService.class);
    TestService service = serviceController.create().get();

    service.onStartCommand(staleSelfIntent(), /* flags= */ 0, /* startId= */ 1);

    // The promotion still happens when allowed (it satisfies startForegroundService()), and the
    // stop removes it again.
    assertThat(shadowOf(service).getLastForegroundNotificationId()).isNotEqualTo(0);
    assertThat(shadowOf(service).isForegroundStopped()).isTrue();
    assertThat(shadowOf(service).isStoppedBySelf()).isTrue();
    serviceController.destroy();
  }

  @Test
  @Config(shadows = ShadowServiceThrowingOtherIllegalState.class)
  public void staleStartIntent_otherIllegalStateException_isNotSwallowed() {
    ServiceController<TestService> serviceController = Robolectric.buildService(TestService.class);
    TestService service = serviceController.create().get();

    assertThrows(
        IllegalStateException.class,
        () -> service.onStartCommand(staleSelfIntent(), /* flags= */ 0, /* startId= */ 1));
    serviceController.destroy();
  }

  private static Context context() {
    return ApplicationProvider.getApplicationContext();
  }

  private static Intent staleSelfIntent() {
    return new Intent(context(), TestService.class)
        .putExtra(SELF_INTENT_UID_KEY, "uid-of-a-destroyed-instance");
  }

  private static final class TestService extends MediaSessionService {
    @Nullable
    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
      return null;
    }
  }

  /** What API 31+ does when foreground-service starts are disallowed at that moment. */
  @Implements(Service.class)
  public static class ShadowServiceRefusingForeground extends ShadowService {
    @Implementation
    @Override
    protected void startForeground(int id, Notification notification, int foregroundServiceType) {
      throw new ForegroundServiceStartNotAllowedException("startForeground() not allowed");
    }
  }

  /** Any other IllegalStateException must keep propagating. */
  @Implements(Service.class)
  public static class ShadowServiceThrowingOtherIllegalState extends ShadowService {
    @Implementation
    @Override
    protected void startForeground(int id, Notification notification, int foregroundServiceType) {
      throw new IllegalStateException("unrelated");
    }
  }
}
