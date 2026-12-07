package com.shiguang.takeout.service;

import com.shiguang.takeout.common.BusinessException;
import com.shiguang.takeout.common.JwtUtil;
import com.shiguang.takeout.dto.UserLoginDTO;
import com.shiguang.takeout.entity.User;
import com.shiguang.takeout.mapper.UserMapper;
import com.shiguang.takeout.vo.UserLoginVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 用户端登录：手机号 + 短信验证码
 *
 * 这个类是全篇最值得看的一段代码：注册和登录被合并成了同一个方法。
 *
 * 为什么可以合并？
 *   手机号 + 验证码的方式里，「能不能证明这个手机号是你的」这一步，
 *   登录和注册是完全一样的。既然已经验证过了，就没必要再让用户填一次表单。
 *
 * 流程：
 *   验证码对不对 → 按手机号查人 → 查不到就插入 → 签发令牌
 */
@Service
@RequiredArgsConstructor
public class UserAuthService {

    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;

    /** 内存里暂存手机号对应的验证码；真实项目应换成 Redis，并设置 5 分钟过期 */
    private final ConcurrentHashMap<String, String> codeStore = new ConcurrentHashMap<>();

    private static final Random RANDOM = new Random();

    /**
     * 发送验证码
     *
     * 1. 生成 6 位随机数，不足 6 位前面补 0
     * 2. 存进 codeStore，登录时用来比对
     * 3. 打印到控制台代替发短信，验证码不放在接口响应里
     *
     * 真实项目这里应该：
     *   1. 调用短信服务商接口发出去
     *   2. 存进 Redis，设 5 分钟过期
     *   3. 做频率限制（同一手机号 60 秒一次、一天 10 次）
     */
    public void sendCode(String phone) {
        if (phone == null || !phone.matches("^1[3-9]\\d{9}$")) {
            throw new BusinessException("手机号格式不正确");
        }
        String code = String.format("%06d", RANDOM.nextInt(1000000));
        codeStore.put(phone, code);
        // 模拟发短信：上线前必须换成短信服务商接口，验证码绝不能出现在响应里
        System.out.println("[模拟短信] 手机号 " + phone + " 的验证码：" + code);
    }

    /**
     * 登录 / 注册
     */
    public UserLoginVO login(UserLoginDTO dto) {
        // ① 校验验证码
        String expected = codeStore.get(dto.getPhone());
        if (expected == null) {
            throw new BusinessException("验证码已过期，请重新获取");
        }
        if (!expected.equals(dto.getCode())) {
            throw new BusinessException("验证码不正确");
        }
        // 验证码一次性使用，校验通过后立刻移除，防止被重复拿去登录
        codeStore.remove(dto.getPhone());

        // ② 按手机号查人
        User user = userMapper.getByPhone(dto.getPhone());
        boolean isNew = false;

        // ③ 查不到 —— 这就是新用户，就地完成注册
        if (user == null) {
            user = new User();
            user.setPhone(dto.getPhone());
            // 昵称自动生成：食光用户 + 手机后四位，例如「食光用户1111」
            user.setName("食光用户" + dto.getPhone().substring(7));
            userMapper.insert(user);
            isNew = true;
        }

        // ④ 签发用户端令牌（用 user-secret，管理端接口验不过）
        String token = jwtUtil.createUserToken(user.getId());
        return new UserLoginVO(token, user.getId(), user.getPhone(), user.getName(), isNew);
    }

    public User getById(Long id) {
        return userMapper.getById(id);
    }
}
