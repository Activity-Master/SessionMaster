package com.guicedee.activitymaster.sessions.nativeimage;

import com.guicedee.activitymaster.fsdm.client.services.annotations.InvolvedPartyEvent;
import com.guicedee.activitymaster.fsdm.client.services.annotations.LogItemEvent;
import com.guicedee.activitymaster.sessions.SessionLoginService;
import com.guicedee.nativeimage.GuiceNativeConfiguration;
import com.guicedee.nativeimage.GuiceNativeRegistration;

/** Prepares the involved-party and audit interceptors on session login transitions. */
public final class SessionMasterNativeInterception implements GuiceNativeConfiguration {
    @Override
    public void configure(GuiceNativeRegistration registration) {
        registration.intercept(
                SessionLoginService.class,
                method -> method.isAnnotationPresent(InvolvedPartyEvent.class)
                        || method.isAnnotationPresent(LogItemEvent.class));
    }
}
