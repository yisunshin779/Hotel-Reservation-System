import { Link } from 'react-router-dom'
import PageHead from '../components/PageHead'
import { AmenityApi } from '../api/amenities'
import { useAuth } from '../store/auth'

export default function AmenitiesPage() {
  const role = useAuth(state => state.user?.role)
  const staff = !!role && role !== 'guest'
  return <div className="amenities-page">
    <PageHead title="Dịch vụ tiện ích" sub="Khám phá các trải nghiệm có thể lên lịch trong chuyến đi. Danh mục hiện là bản giới thiệu demo."
      crumbs={[{ to: '/', label: 'Trang chủ' }, { label: 'Dịch vụ tiện ích' }]} actions={staff ? undefined : <Link className="btn nav-cta" to="/my-amenities">Đơn của tôi</Link>} />
    <div className="amenity-grid">{AmenityApi.list().map((item) => <article className="amenity-card" key={item.id}>
      <Link to={`/amenities/${item.id}`} className="amenity-card-image"><img src={item.image} alt="" loading="lazy" /></Link>
      <div className="amenity-card-body"><span>{item.category}</span><h2>{item.name}</h2><p>{item.description}</p>
        <Link to={`/amenities/${item.id}`} className="btn primary">Xem chi tiết dịch vụ</Link></div>
    </article>)}</div>
    <p className="amenity-note">Các tiện ích, giờ phục vụ và khả năng nhận lịch cần được xác nhận với từng chi nhánh.</p>
  </div>
}
