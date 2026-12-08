package com.shiguang.takeout.service;

import com.shiguang.takeout.common.BusinessException;
import com.shiguang.takeout.common.JwtUtil;
import com.shiguang.takeout.common.ResultCode;
import com.shiguang.takeout.dto.AdminLoginDTO;
import com.shiguang.takeout.dto.PasswordDTO;
import com.shiguang.takeout.entity.Employee;
import com.shiguang.takeout.mapper.EmployeeMapper;
import com.shiguang.takeout.vo.AdminLoginVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 管理端账号业务：登录、新增账号、改密码
 */
@Service
@RequiredArgsConstructor
public class EmployeeService {

    /** 新增账号时的默认密码 */
    private static final String DEFAULT_PASSWORD = "123456";

    private final EmployeeMapper employeeMapper;
    private final BCryptPasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    /** 登录失败记录：key=用户名，value=失败次数 + 窗口开始时间 */
    private final ConcurrentHashMap<String, LoginFailRecord> failRecords = new ConcurrentHashMap<>();

    /** 5 分钟内最多允许失败 5 次，超过就锁定 */
    private static final int MAX_FAIL_COUNT = 5;
    private static final long LOCK_WINDOW_MS = 5 * 60 * 1000L;

    /** 失败记录：count 是窗口内失败次数，firstFailTime 是窗口开始时间 */
    private static class LoginFailRecord {
        int count;
        long firstFailTime;
    }

    /**
     * 登录：四道关卡，缺一不可
     *
     * ① 账号存在吗
     * ② 密码对得上吗
     * ③ 账号被停用了吗
     * ④ 签发令牌
     *
     * 注意 ① 和 ② 的报错文案完全一样 —— 这是刻意的。
     * 如果 ① 提示「账号不存在」、② 提示「密码错误」，攻击者就能靠报错差异
     * 一个个试出哪些账号是真实存在的（这叫「账号枚举」）。
     */
    public AdminLoginVO login(AdminLoginDTO dto) {
        String username = dto.getUsername().trim();
        long now = System.currentTimeMillis();

        // 先清理超过 5 分钟的旧记录；还在窗口内且已达上限，直接拒绝登录
        LoginFailRecord record = failRecords.get(username);
        if (record != null) {
            if (now - record.firstFailTime > LOCK_WINDOW_MS) {
                failRecords.remove(username);
                record = null;
            } else if (record.count >= MAX_FAIL_COUNT) {
                throw new BusinessException(ResultCode.BUSINESS_ERROR, "账号已锁定，请 5 分钟后再试");
            }
        }

        // ① 查账号。trim() 去掉用户误输入的首尾空格
        Employee employee = employeeMapper.getByUsername(username);
        if (employee == null) {
            boolean locked = recordFailure(username, now);
            throw locked
                    ? new BusinessException(ResultCode.BUSINESS_ERROR, "失败次数过多，账号已锁定，请 5 分钟后再试")
                    : new BusinessException(ResultCode.PASSWORD_ERROR, "账号或密码错误");
        }

        // ② 校验密码：不是解密比对，而是把明文再算一遍哈希，比较结果
        if (!passwordEncoder.matches(dto.getPassword(), employee.getPassword())) {
            boolean locked = recordFailure(username, now);
            throw locked
                    ? new BusinessException(ResultCode.BUSINESS_ERROR, "失败次数过多，账号已锁定，请 5 分钟后再试")
                    : new BusinessException(ResultCode.PASSWORD_ERROR, "账号或密码错误");
        }

        // ③ 校验状态：密码对了，但账号可能已被管理员停用
        if (employee.getStatus() != null && employee.getStatus() == 0) {
            throw new BusinessException(ResultCode.BUSINESS_ERROR, "该账号已被禁用，请联系管理员");
        }

        // ④ 签发令牌。登录成功，清零失败次数
        failRecords.remove(username);
        String token = jwtUtil.createAdminToken(employee.getId(), employee.getUsername(), employee.getName());
        return new AdminLoginVO(token, employee.getId(), employee.getUsername(), employee.getName(), employee.getRole());
    }

    /**
     * 记一次失败，返回是否已达到锁定上限
     */
    private boolean recordFailure(String username, long now) {
        LoginFailRecord record = failRecords.computeIfAbsent(username, k -> {
            LoginFailRecord r = new LoginFailRecord();
            r.firstFailTime = now;
            return r;
        });
        record.count++;
        return record.count >= MAX_FAIL_COUNT;
    }

    /** 查当前登录人。返回前把密码哈希抹掉，避免跟着响应泄露出去 */
    public Employee getById(Long id) {
        Employee e = employeeMapper.getById(id);
        if (e != null) {
            e.setPassword(null);
        }
        return e;
    }

    /**
     * 新增账号（管理端的「注册」）
     *
     * 三个关键动作：
     *   1. 查重 —— 应用层先挡一次
     *   2. encode —— 明文转哈希，绝不明文入库
     *   3. 兜底 —— 数据库唯一索引 uk_employee_username 挡住并发插入
     */
    public void save(Employee employee) {
        if (!StringUtils.hasText(employee.getUsername())) {
            throw new BusinessException("请输入登录账号");
        }
        if (!StringUtils.hasText(employee.getName())) {
            throw new BusinessException("请输入姓名");
        }
        if (employeeMapper.countByUsername(employee.getUsername().trim(), null) > 0) {
            throw new BusinessException("账号已存在，请更换");
        }

        // 没填密码就用默认密码
        String raw = StringUtils.hasText(employee.getPassword()) ? employee.getPassword() : DEFAULT_PASSWORD;

        employee.setUsername(employee.getUsername().trim());
        // ★ 核心：明文 → BCrypt 哈希。同一个密码每次 encode 结果都不同（因为盐随机）
        employee.setPassword(passwordEncoder.encode(raw));
        employee.setRole(StringUtils.hasText(employee.getRole()) ? employee.getRole() : "EMPLOYEE");
        employee.setStatus(employee.getStatus() == null ? 1 : employee.getStatus());

        employeeMapper.insert(employee);
    }

    /**
     * 修改密码
     *
     * 必须先验原密码，否则令牌被盗后攻击者可以直接改密占号。
     */
    public void changePassword(Long id, PasswordDTO dto) {
        Employee employee = employeeMapper.getById(id);
        if (employee == null) {
            throw new BusinessException("账号不存在");
        }
        if (!passwordEncoder.matches(dto.getOldPassword(), employee.getPassword())) {
            throw new BusinessException("原密码不正确");
        }
        if (dto.getNewPassword().length() < 6) {
            throw new BusinessException("新密码至少 6 位");
        }

        Employee update = new Employee();
        update.setId(id);
        update.setPassword(passwordEncoder.encode(dto.getNewPassword()));
        employeeMapper.update(update);
    }
}
