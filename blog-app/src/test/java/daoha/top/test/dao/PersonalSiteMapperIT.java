package daoha.top.test.dao;

import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.infrastructure.dao.IArticleDao;
import daoha.top.infrastructure.dao.ICategoryDao;
import daoha.top.infrastructure.dao.IMediaAssetDao;
import daoha.top.infrastructure.dao.IProjectDao;
import daoha.top.infrastructure.dao.ISiteSettingDao;
import daoha.top.infrastructure.dao.IToolCatalogDao;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 通过应用实际加载的映射检查七个 DAO，并在当前配置的库中只读查询站点设置。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class PersonalSiteMapperIT {

    @Autowired
    private ApplicationContext context;
    @Autowired
    private SqlSessionFactory factory;

    @Test
    @Transactional(readOnly = true)
    void allInterfacesAreBoundAndSettingsCanBeRead() {
        Configuration mybatis = factory.getConfiguration();
        for (Class<?> dao : List.of(IAdminUserDao.class, IArticleDao.class, ICategoryDao.class,
                IMediaAssetDao.class, IProjectDao.class, ISiteSettingDao.class, IToolCatalogDao.class)) {
            assertTrue(mybatis.hasMapper(dao), dao.getName());
            assertNotNull(context.getBean(dao));
            for (Method method : dao.getDeclaredMethods()) {
                String id = dao.getName() + "." + method.getName();
                assertTrue(mybatis.hasStatement(id), id);
            }
        }
        var timezone = context.getBean(ISiteSettingDao.class).findByKey("site_timezone");
        assertNotNull(timezone);
        assertNotNull(timezone.getSettingValue());
        assertNotNull(timezone.getUpdatedAt());
    }
}
