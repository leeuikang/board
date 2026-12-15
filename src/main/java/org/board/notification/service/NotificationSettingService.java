package org.board.notification.service;

import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.board.member.domain.Member;
import org.board.member.repository.MemberRepository;
import org.board.notification.domain.NotificationSetting;
import org.board.notification.domain.NotificationType;
import org.board.notification.dto.NotificationSettingsResponse;
import org.board.notification.repository.NotificationSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 알림 설정(docs/39). 끈 종류만 행으로 두고, 행이 없으면 받는다. 정지·미인증 회원도 바꿀 수 있다. */
@Service
@Transactional(readOnly = true)
public class NotificationSettingService {

    private final NotificationSettingRepository notificationSettingRepository;
    private final MemberRepository memberRepository;

    public NotificationSettingService(NotificationSettingRepository notificationSettingRepository,
                                      MemberRepository memberRepository) {
        this.notificationSettingRepository = notificationSettingRepository;
        this.memberRepository = memberRepository;
    }

    public NotificationSettingsResponse findMine(String email) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        return NotificationSettingsResponse.fromDisabled(notificationSettingRepository.findTypesByMemberId(member.getId()));
    }

    /**
     * 본문에 준 종류만 바꾸고 모든 종류의 현재 값을 돌려준다. 값은 JSON true·false만 받는다.
     * 회원을 먼저 잠가(docs/08) 같은 회원의 동시 변경이 차례로 처리되고, 탈퇴와 겹치면 401이다.
     */
    @Transactional
    public NotificationSettingsResponse update(String email, Map<String, Object> changes) {
        Map<NotificationType, Boolean> parsed = parse(changes);
        Member member = memberRepository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        Set<NotificationType> disabled = EnumSet.noneOf(NotificationType.class);
        disabled.addAll(notificationSettingRepository.findTypesByMemberId(member.getId()));
        List<NotificationType> toEnable = parsed.keySet().stream()
                .filter(type -> parsed.get(type) && disabled.contains(type)).toList();
        if (!toEnable.isEmpty()) {
            notificationSettingRepository.deleteByMemberIdAndTypeIn(member.getId(), toEnable);
            toEnable.forEach(disabled::remove);
        }
        parsed.forEach((type, on) -> {
            if (!on && disabled.add(type)) {
                notificationSettingRepository.save(new NotificationSetting(member, type));
            }
        });
        return NotificationSettingsResponse.fromDisabled(disabled);
    }

    private Map<NotificationType, Boolean> parse(Map<String, Object> changes) {
        Map<NotificationType, Boolean> parsed = new EnumMap<>(NotificationType.class);
        changes.forEach((key, value) -> {
            NotificationType type = Arrays.stream(NotificationType.values())
                    .filter(t -> t.name().equals(key)).findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_NOTIFICATION_SETTING));
            if (!(value instanceof Boolean on)) {
                throw new BusinessException(ErrorCode.INVALID_NOTIFICATION_SETTING);
            }
            parsed.put(type, on);
        });
        return parsed;
    }
}
