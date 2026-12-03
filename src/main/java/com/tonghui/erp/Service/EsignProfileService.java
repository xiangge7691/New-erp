package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tonghui.erp.Common.Dto.Doc.DocDtos;
import com.tonghui.erp.Common.utils.EntityUtils;
import com.tonghui.erp.Data.Entity.EsignProfile;
import com.tonghui.erp.Data.Entity.FileInfo;
import com.tonghui.erp.Data.Entity.PersonnelFile;
import com.tonghui.erp.Data.mapper.EsignProfileMapper;
import com.tonghui.erp.Data.mapper.PersonnelFileMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;

/**
 * 电子签名档案服务
 * <p>
 * 签名主体是人员档案（personnel_file），账号只用于定位当前登录人；
 * 签名图以文件形式保存，档案表只存文件ID与尺寸。
 * </p>
 */
@Service
public class EsignProfileService {

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    @Autowired
    private EsignProfileMapper profileMapper;

    @Autowired
    private PersonnelFileMapper personnelFileMapper;

    @Autowired
    private FileStorageService fileStorageService;

    @Autowired
    private FileInfoService fileInfoService;

    /** 是否允许维护他人的签名（验证版默认开启，正式版应关闭并接入权限） */
    @Value("${esign.allow-manage-others:true}")
    private boolean allowManageOthers;

    // endregion

    // region 查询
    // ===================================
    // 查询
    // ===================================

    /**
     * 获取当前登录人的人员档案
     *
     * @return 人员档案
     * @throws IllegalArgumentException 未绑定人员档案
     */
    public PersonnelFile requireCurrentPersonnel() {
        Long userId = EntityUtils.getCurrentUserId();
        PersonnelFile personnel = personnelFileMapper.selectOne(
                new LambdaQueryWrapper<PersonnelFile>().eq(PersonnelFile::getUserId, userId));
        if (personnel == null) {
            throw new IllegalArgumentException("当前账号未绑定人员档案，不能使用电子签名");
        }
        if (personnel.getStatus() != null && personnel.getStatus() != 1) {
            throw new IllegalArgumentException("人员档案已离职，不能使用电子签名");
        }
        return personnel;
    }

    /**
     * 按人员档案ID获取签名档案
     */
    public EsignProfile getByPersonnel(Long personnelFileId) {
        return profileMapper.selectOne(new LambdaQueryWrapper<EsignProfile>()
                .eq(EsignProfile::getPersonnelFileId, personnelFileId));
    }

    /**
     * 当前登录人的签名档案
     */
    public EsignProfile getCurrent() {
        return getByPersonnel(requireCurrentPersonnel().getPersonnelFileId());
    }

    /**
     * 按人员档案ID获取签名档案（未指定时取当前登录人）
     */
    public EsignProfile getByPersonnelOrCurrent(Long personnelFileId) {
        if (personnelFileId == null) {
            return getCurrent();
        }
        return getByPersonnel(personnelFileId);
    }

    /**
     * 校验人员档案存在且在职
     */
    public PersonnelFile requirePersonnel(Long personnelFileId) {
        if (personnelFileId == null) {
            return requireCurrentPersonnel();
        }
        PersonnelFile personnel = personnelFileMapper.selectById(personnelFileId);
        if (personnel == null) {
            throw new IllegalArgumentException("人员档案不存在：" + personnelFileId);
        }
        if (personnel.getStatus() != null && personnel.getStatus() != 1) {
            throw new IllegalArgumentException("人员档案已离职，不能维护签名");
        }
        if (!allowManageOthers) {
            PersonnelFile current = requireCurrentPersonnel();
            if (!current.getPersonnelFileId().equals(personnelFileId)) {
                throw new IllegalArgumentException("无权维护他人的签名");
            }
        }
        return personnel;
    }

    /**
     * 转 DTO
     */
    public DocDtos.Profile toDto(EsignProfile profile, PersonnelFile personnel) {
        if (profile == null) {
            return null;
        }
        DocDtos.Profile dto = new DocDtos.Profile();
        dto.setProfileId(profile.getProfileId());
        dto.setPersonnelFileId(profile.getPersonnelFileId());
        dto.setSignImageFileId(profile.getSignImageFileId());
        dto.setStatus(profile.getStatus());
        dto.setImageWidth(profile.getImageWidth());
        dto.setImageHeight(profile.getImageHeight());
        dto.setImageUrl(profile.getSignImageFileId() == null ? null : "/api/esign/profile/image");
        if (personnel != null) {
            dto.setPersonnelName(personnel.getName());
            dto.setEmployeeNo(personnel.getEmployeeNo());
        }
        return dto;
    }

    // endregion

    // region 保存签名图
    // ===================================
    // 保存签名图
    // ===================================

    /**
     * 保存当前登录人的签名图
     *
     * @param file 签名图片（PNG/JPEG，≤500KB，≤1000x400）
     * @return 签名档案
     */
    @Transactional(rollbackFor = Exception.class)
    public EsignProfile saveImage(MultipartFile file, Long personnelFileId) throws Exception {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("签名图片不能为空");
        }
        String contentType = file.getContentType();
        if (!"image/png".equalsIgnoreCase(contentType) && !"image/jpeg".equalsIgnoreCase(contentType)) {
            throw new IllegalArgumentException("签名图片只支持 PNG/JPEG");
        }
        if (file.getSize() > 500 * 1024L) {
            throw new IllegalArgumentException("签名图片不能超过 500KB");
        }

        int width = 0;
        int height = 0;
        try (InputStream in = file.getInputStream()) {
            BufferedImage image = ImageIO.read(in);
            if (image == null) {
                throw new IllegalArgumentException("无法读取签名图片");
            }
            width = image.getWidth();
            height = image.getHeight();
        }
        if (width > 1000 || height > 400) {
            throw new IllegalArgumentException("签名图片尺寸不能超过 1000x400");
        }

        PersonnelFile personnel = requirePersonnel(personnelFileId);
        EsignProfile profile = getByPersonnel(personnel.getPersonnelFileId());
        Long oldFileId = profile == null ? null : profile.getSignImageFileId();

        FileInfo fileInfo = fileStorageService.uploadFile(file, "ESIGN_SIGNATURE", "电子签名图片");
        fileInfoService.save(fileInfo);

        if (profile == null) {
            profile = new EsignProfile();
            profile.setPersonnelFileId(personnel.getPersonnelFileId());
            profile.setUserId(EntityUtils.getCurrentUserId());
            profile.setStatus(1);
            profile.setIsDeleted(0);
            profile.setVersion(0);
        }
        profile.setSignImageFileId(fileInfo.getFileId());
        profile.setImageWidth(width);
        profile.setImageHeight(height);
        profile.setStatus(1);

        if (profile.getProfileId() == null) {
            profileMapper.insert(profile);
        } else {
            profileMapper.updateById(profile);
        }

        if (oldFileId != null && !oldFileId.equals(fileInfo.getFileId())) {
            fileInfoService.deleteFile(oldFileId);
        }
        return profile;
    }

    /**
     * 启用/停用
     */
    public void setStatus(int status, Long personnelFileId) {
        EsignProfile profile = getByPersonnelOrCurrent(personnelFileId);
        if (profile == null) {
            throw new IllegalArgumentException("尚未设置签名，无法切换状态");
        }
        profile.setStatus(status);
        profileMapper.updateById(profile);
    }

    /**
     * 读取签名图字节
     */
    public byte[] readImage(EsignProfile profile) throws Exception {
        if (profile == null || profile.getSignImageFileId() == null) {
            throw new IllegalArgumentException("尚未设置签名图片");
        }
        try (InputStream in = fileInfoService.getFileInputStream(profile.getSignImageFileId())) {
            return in.readAllBytes();
        }
    }

    /**
     * 读取签名图内容类型
     */
    public String imageContentType(EsignProfile profile) {
        if (profile == null || profile.getSignImageFileId() == null) {
            return "image/png";
        }
        FileInfo info = fileInfoService.getById(profile.getSignImageFileId());
        return info == null || info.getContentType() == null ? "image/png" : info.getContentType();
    }
    // endregion
}
