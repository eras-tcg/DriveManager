package com.drive.drive_manager.simulator.room;

import com.drive.drive_manager.role.OnRole;
import com.drive.drive_manager.role.ServerRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

@Component
@OnRole({ServerRole.ALL, ServerRole.GAME})
public class GameDisconnectListener implements ApplicationListener<SessionDisconnectEvent> {

    @Autowired
    private RoomService roomService;

    @Override
    public void onApplicationEvent(SessionDisconnectEvent event) {
        roomService.handleSessionDisconnect(event.getSessionId());
    }
}
