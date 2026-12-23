package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.SecurityService;
import com.matmuh.matmuhsite.business.abstracts.UserService;
import com.matmuh.matmuhsite.business.constants.UserMessages;
import com.matmuh.matmuhsite.core.dtos.common.PageDto;
import com.matmuh.matmuhsite.core.dtos.user.request.CreateUserRequestDto;
import com.matmuh.matmuhsite.core.dtos.user.response.UserDto;
import com.matmuh.matmuhsite.core.exceptions.BusinessRuleException;
import com.matmuh.matmuhsite.core.exceptions.ResourceAlreadyExistsException;
import com.matmuh.matmuhsite.core.exceptions.ResourceNotFoundException;
import com.matmuh.matmuhsite.core.mappers.UserMapper;
import com.matmuh.matmuhsite.core.utilities.results.*;
import com.matmuh.matmuhsite.core.utilities.schema.SystemUserSeed;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import com.matmuh.matmuhsite.core.helpers.LogMasks;

@Service
public class UserManager implements UserService {

    private static final Set<Role> MANAGEABLE_ROLES = Set.of(Role.ROLE_EDITOR);

    private final UserDao userDao;

    private final PasswordEncoder passwordEncoder;


    private final Logger logger = LoggerFactory.getLogger(UserManager.class);
    private final UserMapper userMapper;


    public UserManager(UserDao userDao, PasswordEncoder passwordEncoder, UserMapper userMapper) {
        this.userDao = userDao;
        this.passwordEncoder = passwordEncoder;
        this.userMapper = userMapper;
    }

    @Override
    public UserDto getUserById(UUID id) {
        logger.debug("Getting user by id: {}", id);
        User user = userDao.findById(id).orElseThrow(() -> {
            logger.warn("User not found with id: {}", id);
            return new ResourceNotFoundException(UserMessages.USER_NOT_FOUND_WITH_ID);
        });

        return userMapper.toDto(user);
    }

    @Override
    @Transactional
    public UserDto createUser(CreateUserRequestDto createUserRequestDto) {
        logger.info("Creating user with email: {}", LogMasks.email(createUserRequestDto.getEmail()));

        userDao.lockAddress(createUserRequestDto.getEmail());
        if (!userDao.findAllWithAddress(createUserRequestDto.getEmail()).isEmpty()) {
            throw new ResourceAlreadyExistsException(UserMessages.USER_ALREADY_EXISTS);
        }

        User user = new User();
        user.setFirstName(createUserRequestDto.getFirstName());
        user.setLastName(createUserRequestDto.getLastName());
        user.setEmail(createUserRequestDto.getEmail());
        user.setAuthorities(Set.of(Role.ROLE_USER));
        if (createUserRequestDto.getPassword() != null){
            logger.info("");
            user.setPassword(passwordEncoder.encode(createUserRequestDto.getPassword()));
        }

        logger.info("User created with id: {}", user.getId());

        var savedUser = userDao.save(user);

        UserDto userDto = new UserDto();
        userDto.setId(savedUser.getId());
        userDto.setEmail(savedUser.getEmail());
        userDto.setFirstName(savedUser.getFirstName());
        userDto.setLastName(savedUser.getLastName());
        return userDto;

    }

    // Aynı kişinin eşzamanlı ilk girişleri adres kilidinde sıraya girer; ikincisi ilkinin açtığı hesabı bulur.
    @Override
    @Transactional
    public User findOrCreateFromOauth2(User candidate) {
        var email = candidate.getEmail();
        userDao.lockAddress(email);
        var accounts = userDao.findAllWithAddress(email);

        if (accounts.isEmpty()) {
            var created = userDao.save(candidate);
            logger.info("User created from OAuth2 with id: {}", created.getId());
            return created;
        }

        var blocked = blockedAmong(accounts);
        if (blocked.isPresent()) {
            return blocked.get();
        }

        var account = userDao.oldestOf(accounts).orElseThrow();
        if (!Objects.equals(account.getDepartment(), candidate.getDepartment())) {
            userDao.updateDepartment(account.getId(), candidate.getDepartment());
            account.setDepartment(candidate.getDepartment());
        }
        logger.info("Existing user signs in with OAuth2: {}", account.getId());
        return account;
    }

    private Optional<User> blockedAmong(List<User> accounts) {
        return accounts.stream().filter(account -> !account.isAccountNonLocked()).findFirst();
    }

    @Override
    public User getUserEntityByEmail(String email) {
        logger.debug("Getting user entity by email: {}", LogMasks.email(email));
        return userDao.findByEmail(email).orElseThrow(() -> {
            logger.warn("User entity not found with email: {}", LogMasks.email(email));
            return new ResourceNotFoundException(UserMessages.USER_NOT_FOUND_WITH_EMAIL);
        });
    }

    @Override
    public UserDto getUserByEmail(String email) {
        logger.debug("Getting user by email: {}", LogMasks.email(email));

        User user = userDao.findByEmail(email).orElseThrow(() -> {
            logger.info("User not found with email: {}", LogMasks.email(email));
            throw new  ResourceNotFoundException(UserMessages.USER_NOT_FOUND_WITH_EMAIL);
        });

        return userMapper.toDto(user);

    }

    @Override
    public List<UserDto> getUsers() {
        logger.debug("Getting all users");
        List<User> users = userDao.findAll();
        return userMapper.toDtoList(users);
    }


    @Override
    public PageDto<UserDto> getUsers(Role role, String search, Boolean blocked, Pageable pageable) {
        logger.debug("Getting users role={} search={} blocked={} page={}", role, search, blocked, pageable.getPageNumber());
        var page = userDao.search(role, search == null || search.isBlank() ? null : search.trim(), blocked, pageable);
        return PageDto.of(page, userMapper::toDto);
    }

    @Override
    public UserDto grantRole(UUID userId, Role role) {
        logger.info("Granting role {} to user {}", role, userId);

        User user = requireManageable(userId, role);
        var authorities = EnumSet.noneOf(Role.class);
        if (user.getAuthorities() != null) {
            authorities.addAll(user.getAuthorities());
        }
        authorities.add(Role.ROLE_USER);
        authorities.add(role);
        user.setAuthorities(authorities);

        var saved = userDao.save(user);
        logger.info("Role {} granted to user {}", role, userId);
        return userMapper.toDto(saved);
    }

    @Override
    public UserDto revokeRole(UUID userId, Role role) {
        logger.info("Revoking role {} from user {}", role, userId);

        User user = requireManageable(userId, role);
        var authorities = EnumSet.noneOf(Role.class);
        if (user.getAuthorities() != null) {
            authorities.addAll(user.getAuthorities());
        }
        authorities.remove(role);
        authorities.add(Role.ROLE_USER);
        user.setAuthorities(authorities);

        var saved = userDao.save(user);
        logger.info("Role {} revoked from user {}", role, userId);
        return userMapper.toDto(saved);
    }

    private User requireManageable(UUID userId, Role role) {
        if (role == null || !MANAGEABLE_ROLES.contains(role)) {
            logger.warn("Refused to manage role {} through the role endpoint", role);
            throw new BusinessRuleException(UserMessages.ROLE_NOT_MANAGEABLE);
        }
        return requireUser(userId);
    }

    @Override
    public UserDto blockUser(UUID userId) {
        logger.info("Blocking user {}", userId);

        User user = requireUser(userId);
        if (SystemUserSeed.SYSTEM_USER_ID.equals(userId)
                || isAdmin(user)
                // Bir satırın engeli adresin tamamını kapatır; yönetici kendi ikinci satırıyla dışarıda kalmasın.
                || userDao.findAllWithAddress(user.getEmail()).stream().anyMatch(this::isAdmin)) {
            logger.warn("Refused to block user {}", userId);
            throw new BusinessRuleException(UserMessages.USER_NOT_BLOCKABLE);
        }
        if (user.getBlockedAt() == null) {
            user.setBlockedAt(Instant.now().truncatedTo(ChronoUnit.SECONDS));
            user = userDao.save(user);
            logger.info("User {} blocked", userId);
        }
        return userMapper.toDto(user);
    }

    @Override
    public UserDto unblockUser(UUID userId) {
        logger.info("Unblocking user {}", userId);

        User user = requireUser(userId);
        if (user.getBlockedAt() != null) {
            user.setBlockedAt(null);
            user = userDao.save(user);
            logger.info("User {} unblocked", userId);
        }
        return userMapper.toDto(user);
    }

    private boolean isAdmin(User user) {
        return user.getAuthorities() != null && user.getAuthorities().contains(Role.ROLE_ADMIN);
    }

    private User requireUser(UUID userId) {
        return userDao.findById(userId).orElseThrow(() -> {
            logger.warn("User not found with id: {}", userId);
            return new ResourceNotFoundException(UserMessages.USER_NOT_FOUND_WITH_ID);
        });
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        var accounts = userDao.findAllWithAddress(username);
        // Adresin herhangi bir satırı engelliyse engelli satır döner: ikinci satır ya da yazım engeli aşmasın.
        return blockedAmong(accounts).or(() -> userDao.oldestSpelled(username, accounts)).orElseThrow(() -> {
            logger.warn("User entity not found with email: {}", LogMasks.email(username));
            return new ResourceNotFoundException(UserMessages.USER_NOT_FOUND_WITH_EMAIL);
        });
    }


}
